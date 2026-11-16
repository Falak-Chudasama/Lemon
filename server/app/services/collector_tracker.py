"""
Lemon Collector Health Tracking Engine.
Tracks native C# collector, Python Win32 monitor, and Chromium extension health,
distinguishing between true inactivity, background suspension, and collector failure.
"""
import sys
import json
import logging
from typing import Dict, Any, List, Optional
from sqlalchemy import select
from app.core.security import time_authority
from app.core.database import AsyncSessionFactory
from app.models.db_models import CollectorHealthModel

logger = logging.getLogger("lemon.collector_tracker")

# Default registered collector types
DEFAULT_COLLECTORS = {
    "native-csharp": "native_windows",
    "python-win32": "python_companion",
    "chromium-extension": "browser_extension",
}

class CollectorTracker:
    def __init__(self):
        self._collectors: Dict[str, Dict[str, Any]] = {}
        # Pre-seed default collectors
        now = time_authority.now()
        for cid, ctype in DEFAULT_COLLECTORS.items():
            self._collectors[cid] = {
                "collector_id": cid,
                "collector_type": ctype,
                "version": "1.0.0",
                "first_seen_utc": now,
                "last_seen_utc": 0.0,
                "last_heartbeat_utc": 0.0,
                "last_event_utc": None,
                "last_event_type": None,
                "total_events_ingested": 0,
                "last_error": None,
                "details": {}
            }

    async def initialize(self):
        """Loads persistent collector records from database."""
        try:
            async with AsyncSessionFactory() as session:
                stmt = select(CollectorHealthModel)
                res = await session.execute(stmt)
                records = res.scalars().all()
                for r in records:
                    self._collectors[r.collector_id] = {
                        "collector_id": r.collector_id,
                        "collector_type": r.collector_type,
                        "version": r.version,
                        "first_seen_utc": r.first_seen_utc,
                        "last_seen_utc": r.last_seen_utc,
                        "last_heartbeat_utc": r.last_heartbeat_utc,
                        "last_event_utc": r.last_event_utc,
                        "last_event_type": r.last_event_type,
                        "total_events_ingested": r.total_events_ingested,
                        "last_error": r.last_error,
                        "details": json.loads(r.details_json) if r.details_json else {}
                    }
        except Exception as exc:
            logger.warning(f"Could not load collector health history: {exc}")

    def record_event(
        self,
        collector_id: str,
        event_type: str,
        timestamp_utc: float,
        details: Optional[Dict[str, Any]] = None
    ):
        cid = collector_id or "native-csharp"
        ctype = DEFAULT_COLLECTORS.get(cid, "custom")
        now = time_authority.now()

        if cid not in self._collectors:
            self._collectors[cid] = {
                "collector_id": cid,
                "collector_type": ctype,
                "version": "1.0.0",
                "first_seen_utc": timestamp_utc,
                "last_seen_utc": timestamp_utc,
                "last_heartbeat_utc": now,
                "last_event_utc": timestamp_utc,
                "last_event_type": event_type,
                "total_events_ingested": 1,
                "last_error": None,
                "details": details or {}
            }
        else:
            c = self._collectors[cid]
            c["last_seen_utc"] = max(c["last_seen_utc"], timestamp_utc)
            c["last_heartbeat_utc"] = now
            c["last_event_utc"] = timestamp_utc
            c["last_event_type"] = event_type
            c["total_events_ingested"] += 1
            if details:
                c["details"].update(details)

    def record_heartbeat(
        self,
        collector_id: str,
        collector_type: Optional[str] = None,
        version: str = "1.0.0",
        last_error: Optional[str] = None,
        metrics: Optional[Dict[str, Any]] = None
    ):
        cid = collector_id or "native-csharp"
        ctype = collector_type or DEFAULT_COLLECTORS.get(cid, "custom")
        now = time_authority.now()

        if cid not in self._collectors:
            self._collectors[cid] = {
                "collector_id": cid,
                "collector_type": ctype,
                "version": version,
                "first_seen_utc": now,
                "last_seen_utc": now,
                "last_heartbeat_utc": now,
                "last_event_utc": None,
                "last_event_type": None,
                "total_events_ingested": 0,
                "last_error": last_error,
                "details": metrics or {}
            }
        else:
            c = self._collectors[cid]
            c["last_seen_utc"] = now
            c["last_heartbeat_utc"] = now
            c["version"] = version
            if last_error:
                c["last_error"] = last_error
            if metrics:
                c["details"].update(metrics)

    def compute_status(self, collector_id: str) -> str:
        c = self._collectors.get(collector_id)
        if not c or c["last_seen_utc"] <= 0:
            return "DISCONNECTED"

        now = time_authority.now()
        elapsed = now - c["last_seen_utc"]

        # Chromium Manifest V3 service worker suspension handling
        if c["collector_type"] == "browser_extension":
            if elapsed < 60:
                return "CONNECTED"
            if elapsed < 600:
                # Browser extensions are suspended by Chrome when tabs are idle
                return "IDLE_SUSPENDED"
            return "DISCONNECTED"

        # Native / Companion collectors
        if elapsed < 45:
            return "CONNECTED"
        if elapsed < 300:
            return "STALE"
        return "DISCONNECTED"

    def get_collector_info(self, collector_id: str) -> Optional[Dict[str, Any]]:
        c = self._collectors.get(collector_id)
        if not c:
            return None
        info = dict(c)
        info["status"] = self.compute_status(collector_id)
        return info

    def get_all_collectors(self) -> List[Dict[str, Any]]:
        result = []
        for cid in sorted(self._collectors.keys()):
            info = self.get_collector_info(cid)
            if info:
                result.append(info)
        return result

    def get_active_collector_names(self) -> List[str]:
        return [
            cid for cid in self._collectors.keys()
            if self.compute_status(cid) in ("CONNECTED", "IDLE_SUSPENDED")
        ]

collector_tracker = CollectorTracker()
