"""
Lemon Activity Ingestion and Session Reconstruction Engine.
Processes raw events, manages live active/passive/idle state, reconstructs
activity sessions with millisecond accuracy, and avoids redundant database writes.
"""
import uuid
import json
import logging
from typing import Optional, Dict, Any, List
from sqlalchemy import select, update
from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import RawEventModel, ActivitySessionModel
from app.services.normalizer import url_normalizer
from app.services.collector_tracker import collector_tracker

logger = logging.getLogger("lemon.activity_service")

# Categorization rules
DEV_APPS = {"code.exe", "cursor.exe", "devenv.exe", "windowsterminal.exe", "powershell.exe", "cmd.exe", "pycharm64.exe", "idea64.exe", "rider64.exe", "sublime_text.exe", "git.exe", "antigravity ide.exe", "antigravity.exe"}
COMM_APPS = {"slack.exe", "teams.exe", "telegram.exe", "whatsapp.exe", "discord.exe", "outlook.exe", "thunderbird.exe"}
MEDIA_APPS = {"spotify.exe", "vlc.exe", "steam.exe", "epicgameslauncher.exe"}
BROWSER_APPS = {"chrome.exe", "msedge.exe", "firefox.exe", "brave.exe", "arc.exe", "opera.exe"}
UTILITY_APPS = {"explorer.exe", "notepad.exe", "calc.exe", "taskmgr.exe", "systemsettings.exe"}

def categorize_activity(app_name: str, process_name: str, domain: Optional[str] = None) -> str:
    proc = (process_name or "").lower()
    app = (app_name or "").lower()
    dom = (domain or "").lower()

    if dom:
        if any(x in dom for x in ["youtube.com", "netflix.com", "twitch.tv", "spotify.com"]):
            return "Entertainment"
        if any(x in dom for x in ["github.com", "gitlab.com", "stackoverflow.com", "leetcode.com", "localhost", "127.0.0."]):
            return "Development"
        if any(x in dom for x in ["twitter.com", "x.com", "reddit.com", "facebook.com", "instagram.com"]):
            return "Social"
        if any(x in dom for x in ["gmail.com", "google.com/mail", "mail.", "slack.com"]):
            return "Communication"
        if any(x in dom for x in ["docs.google.com", "notion.so", "jira", "confluence"]):
            return "Work"

    if proc in DEV_APPS or any(x in app for x in ["visual studio", "terminal", "code", "pycharm", "intellij", "antigravity", "cursor"]):
        return "Development"
    if proc in COMM_APPS or any(x in app for x in ["slack", "teams", "telegram", "whatsapp", "discord"]):
        return "Communication"
    if proc in MEDIA_APPS or any(x in app for x in ["spotify", "vlc", "steam", "netflix"]):
        return "Entertainment"
    if proc in UTILITY_APPS or any(x in app for x in ["explorer", "settings", "notepad"]):
        return "Utilities"
    if proc in BROWSER_APPS:
        return "Browsing"

    return "Other"

class ActivityEngine:
    def __init__(self):
        # Current active foreground session
        self.current_session: Optional[Dict[str, Any]] = None
        self.is_user_idle: bool = False
        self.idle_start_timestamp: Optional[float] = None
        # Last observed raw state to eliminate redundant duplicates
        self._last_state: Optional[Dict[str, Any]] = None

    async def ingest_event(
        self,
        event_type: str,
        timestamp_utc: Optional[float] = None,
        app_name: Optional[str] = None,
        process_name: Optional[str] = None,
        window_title: Optional[str] = None,
        url: Optional[str] = None,
        tab_title: Optional[str] = None,
        virtual_desktop: Optional[str] = "Desktop 1",
        device_id: str = "desktop-primary",
        platform: str = "windows",
        collector: str = "native",
        raw_payload: Optional[Dict[str, Any]] = None
    ) -> bool:
        if timestamp_utc is None:
            timestamp_utc = time_authority.now()

        # Deduplication check: ignore duplicate consecutive events with identical core properties
        state_key = {
            "event_type": event_type,
            "process_name": (process_name or "").lower(),
            "window_title": window_title or "",
            "url": url or "",
            "virtual_desktop": virtual_desktop or "Desktop 1"
        }
        if self._last_state == state_key:
            return True  # Deduplicated without write
        self._last_state = state_key

        # Update collector health tracker
        collector_tracker.record_event(
            collector_id=collector,
            event_type=event_type,
            timestamp_utc=timestamp_utc,
            details={"app_name": app_name, "process_name": process_name}
        )

        # Persist raw transition event
        async with AsyncSessionFactory() as session:
            raw_event = RawEventModel(
                device_id=device_id,
                platform=platform,
                collector=collector,
                event_type=event_type,
                timestamp_utc=timestamp_utc,
                app_name=app_name,
                process_name=process_name,
                window_title=window_title,
                url=url,
                tab_title=tab_title,
                virtual_desktop=virtual_desktop,
                raw_payload=json.dumps(raw_payload) if raw_payload else None
            )
            session.add(raw_event)
            await session.commit()

        # Also persist to MongoDB Basket Connection
        try:
            from app.core.mongo import get_mongo_db
            mongo_db = get_mongo_db()
            await mongo_db.raw_events.insert_one({
                "device_id": device_id,
                "platform": platform,
                "collector": collector,
                "event_type": event_type,
                "timestamp_utc": timestamp_utc,
                "app_name": app_name,
                "process_name": process_name,
                "window_title": window_title,
                "url": url,
                "tab_title": tab_title,
                "virtual_desktop": virtual_desktop,
                "raw_payload": raw_payload
            })
        except Exception:
            pass

        # Process session reconstruction state machine
        await self._process_state_transition(
            event_type=event_type,
            timestamp=timestamp_utc,
            app_name=app_name,
            process_name=process_name,
            window_title=window_title,
            url=url,
            tab_title=tab_title,
            virtual_desktop=virtual_desktop,
            device_id=device_id,
            platform=platform,
            collector=collector
        )
        return True

    async def _process_state_transition(
        self,
        event_type: str,
        timestamp: float,
        app_name: Optional[str],
        process_name: Optional[str],
        window_title: Optional[str],
        url: Optional[str],
        tab_title: Optional[str],
        virtual_desktop: Optional[str],
        device_id: str,
        platform: str,
        collector: str
    ):
        # Handle Idle transitions
        if event_type == "IDLE_START":
            self.is_user_idle = True
            self.idle_start_timestamp = timestamp
            return
        elif event_type == "IDLE_END":
            self.is_user_idle = False
            self.idle_start_timestamp = None
            return

        # URL and Title normalisation
        domain = None
        normalized_url = None
        qualified_title = None

        if url:
            domain, _, _, _ = url_normalizer.clean_url(url)
            normalized_url = url_normalizer.normalize_url(url, timestamp)
            tab_key = f"{collector}:{url}"
            qualified_title = url_normalizer.process_tab_title(tab_key, tab_title or "", timestamp)

        category = categorize_activity(app_name or "", process_name or "", domain)

        # Check if the current session needs to be closed or updated
        if self.current_session is not None:
            cur = self.current_session
            same_app = (cur["app_name"] == (app_name or "Unknown")) and (cur["process_name"] == process_name)
            same_url = (cur["normalized_url"] == normalized_url)
            same_desktop = (cur["virtual_desktop"] == (virtual_desktop or "Desktop 1"))

            if same_app and same_url and same_desktop and event_type != "APP_BACKGROUND" and event_type != "CLOSED":
                # Continuous session: update qualified title if progressed
                if qualified_title and not cur["tab_title"]:
                    cur["tab_title"] = qualified_title
                cur["last_heartbeat"] = timestamp
                return

            # Different context: close active session and commit
            await self._commit_current_session(timestamp)

        # Start new session
        if event_type not in ("APP_BACKGROUND", "CLOSED"):
            session_id = str(uuid.uuid4())
            self.current_session = {
                "id": session_id,
                "device_id": device_id,
                "platform": platform,
                "collector": collector,
                "app_name": app_name or (process_name or "Unknown"),
                "process_name": process_name,
                "window_title": window_title,
                "browser_name": (process_name.replace(".exe", "").capitalize()) if (process_name or "").lower() in BROWSER_APPS else None,
                "domain": domain,
                "normalized_url": normalized_url,
                "tab_title": qualified_title or tab_title,
                "start_utc": timestamp,
                "last_heartbeat": timestamp,
                "virtual_desktop": virtual_desktop or "Desktop 1",
                "category": category,
            }

    async def _commit_current_session(self, end_timestamp: float, reason: str = "NORMAL_TRANSITION"):
        if not self.current_session:
            return

        cur = self.current_session
        start_utc = cur["start_utc"]
        duration = max(1.0, end_timestamp - start_utc)

        # Calculate active vs passive vs idle
        idle_secs = 0.0
        if self.is_user_idle and self.idle_start_timestamp:
            idle_secs = max(0.0, end_timestamp - self.idle_start_timestamp)

        active_secs = max(0.0, duration - idle_secs)
        passive_secs = 0.0  # Foreground focused session

        async with AsyncSessionFactory() as session:
            session_model = ActivitySessionModel(
                id=cur["id"],
                device_id=cur["device_id"],
                platform=cur["platform"],
                collector=cur["collector"],
                app_name=cur["app_name"],
                process_name=cur["process_name"],
                window_title=cur["window_title"],
                browser_name=cur["browser_name"],
                domain=cur["domain"],
                normalized_url=cur["normalized_url"],
                tab_title=cur["tab_title"],
                start_utc=start_utc,
                end_utc=end_timestamp,
                duration_seconds=duration,
                active_seconds=active_secs,
                passive_seconds=passive_secs,
                idle_seconds=idle_secs,
                virtual_desktop=cur["virtual_desktop"],
                category=cur["category"],
                is_closed=True,
                termination_reason=reason
            )
            session.add(session_model)
            await session.commit()

        # Also persist to MongoDB Basket Connection
        try:
            from app.core.mongo import get_mongo_db
            mongo_db = get_mongo_db()
            await mongo_db.activity_sessions.insert_one({
                "session_id": cur["id"],
                "device_id": cur["device_id"],
                "platform": cur["platform"],
                "collector": cur["collector"],
                "app_name": cur["app_name"],
                "process_name": cur["process_name"],
                "window_title": cur["window_title"],
                "browser_name": cur["browser_name"],
                "domain": cur["domain"],
                "normalized_url": cur["normalized_url"],
                "tab_title": cur["tab_title"],
                "start_utc": start_utc,
                "end_utc": end_timestamp,
                "duration_seconds": duration,
                "active_seconds": active_secs,
                "passive_seconds": passive_secs,
                "idle_seconds": idle_secs,
                "virtual_desktop": cur["virtual_desktop"],
                "category": cur["category"],
                "is_closed": True,
                "termination_reason": reason
            })
        except Exception:
            pass

        self.current_session = None

    async def flush(self):
        """Commits active session on shutdown."""
        if self.current_session:
            await self._commit_current_session(time_authority.now(), reason="SHUTDOWN")

    def get_active_session_snapshot(self) -> Optional[ActivitySessionModel]:
        """Returns an in-memory snapshot of the currently active foreground session."""
        if not self.current_session:
            return None
        cur = self.current_session
        now = time_authority.now()
        start_utc = cur["start_utc"]
        duration = max(1.0, now - start_utc)

        idle_secs = 0.0
        if self.is_user_idle and self.idle_start_timestamp:
            idle_secs = max(0.0, now - self.idle_start_timestamp)

        active_secs = max(0.0, duration - idle_secs)
        cat = cur.get("category")
        if cat == "Other" or not cat:
            cat = categorize_activity(cur.get("app_name") or "", cur.get("process_name") or "", cur.get("domain"))
            cur["category"] = cat

        return ActivitySessionModel(
            id=cur["id"],
            device_id=cur["device_id"],
            platform=cur["platform"],
            collector=cur["collector"],
            app_name=cur["app_name"],
            process_name=cur["process_name"],
            window_title=cur["window_title"],
            browser_name=cur["browser_name"],
            domain=cur["domain"],
            normalized_url=cur["normalized_url"],
            tab_title=cur["tab_title"],
            start_utc=start_utc,
            end_utc=now,
            duration_seconds=duration,
            active_seconds=active_secs,
            passive_seconds=0.0,
            idle_seconds=idle_secs,
            virtual_desktop=cur["virtual_desktop"],
            category=cat,
            is_closed=False,
            termination_reason="IN_PROGRESS"
        )

activity_engine = ActivityEngine()
