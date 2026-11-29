"""
Lemon Focus Mode Timer Manager.
Enforces a strict countdown timer that turns DNS Shield ON and locks it ON
until the requested Hours + Minutes duration expires. Persists across restarts.
"""
import json
import logging
import time
from typing import Dict, Any
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import SettingsModel

logger = logging.getLogger("lemon.focus_timer")

FOCUS_TIMER_SETTINGS_KEY = "focus_mode_timer"


class FocusTimerManager:
    def __init__(self):
        self.active: bool = False
        self.started_at_utc: float = 0.0
        self.expires_at_utc: float = 0.0
        self.duration_seconds: int = 0
        self._started_monotonic: float = 0.0
        self._has_monotonic_anchor: bool = False

    async def load_from_db(self):
        """Loads persisted Focus Mode timer from SQLite and reconciles expiration."""
        try:
            async with AsyncSessionFactory() as session:
                record = await session.get(SettingsModel, FOCUS_TIMER_SETTINGS_KEY)
                if not record or not record.value:
                    return
                data = json.loads(record.value)
                active = bool(data.get("active", False))
                started = float(data.get("started_at_utc", 0.0))
                expires = float(data.get("expires_at_utc", 0.0))
                duration = int(data.get("duration_seconds", 0))

                now = time_authority.now()
                if active and expires > now and duration > 0:
                    self.active = True
                    self.started_at_utc = started
                    self.expires_at_utc = expires
                    self.duration_seconds = duration
                    # Anchor remaining duration on monotonic clock for this process lifetime
                    remaining = max(0.0, expires - now)
                    self._started_monotonic = time.monotonic() - max(0.0, duration - remaining)
                    self._has_monotonic_anchor = True
                    logger.info(f"Restored active Focus Mode timer ({int(remaining)}s remaining).")
                else:
                    self._reset_in_memory()
                    if active:
                        await self._persist_state()
        except Exception as e:
            logger.warning(f"Could not load Focus Mode timer from DB: {e}")

    def _reset_in_memory(self):
        self.active = False
        self.started_at_utc = 0.0
        self.expires_at_utc = 0.0
        self.duration_seconds = 0
        self._started_monotonic = 0.0
        self._has_monotonic_anchor = False

    async def _persist_state(self):
        now = time_authority.now()
        payload = json.dumps({
            "active": self.active,
            "started_at_utc": self.started_at_utc,
            "expires_at_utc": self.expires_at_utc,
            "duration_seconds": self.duration_seconds,
        })
        try:
            async with AsyncSessionFactory() as session:
                record = await session.get(SettingsModel, FOCUS_TIMER_SETTINGS_KEY)
                if record:
                    record.value = payload
                    record.updated_at = now
                else:
                    session.add(SettingsModel(
                        key=FOCUS_TIMER_SETTINGS_KEY,
                        value=payload,
                        updated_at=now,
                    ))
                await session.commit()
        except Exception as e:
            logger.warning(f"Failed to persist Focus Mode timer: {e}")

    def _reconcile_expiration(self):
        if not self.active:
            return
        if self._has_monotonic_anchor:
            mono_elapsed = time.monotonic() - self._started_monotonic
            mono_remaining = self.duration_seconds - mono_elapsed
            if mono_remaining <= 0:
                self._reset_in_memory()
        else:
            now = time_authority.now()
            if self.expires_at_utc - now <= 0:
                self._reset_in_memory()

    def is_focus_active(self) -> bool:
        self._reconcile_expiration()
        return self.active

    def seconds_remaining(self) -> float:
        self._reconcile_expiration()
        if not self.active:
            return 0.0
        if self._has_monotonic_anchor:
            return max(0.0, self.duration_seconds - (time.monotonic() - self._started_monotonic))
        return max(0.0, self.expires_at_utc - time_authority.now())

    async def start_timer(self, hours: int, minutes: int) -> Dict[str, Any]:
        total_seconds = (int(hours) * 3600) + (int(minutes) * 60)
        if total_seconds <= 0:
            raise ValueError("Timer duration must be at least 1 minute.")

        if self.is_focus_active():
            rem = self.seconds_remaining()
            if total_seconds <= rem:
                raise ValueError(
                    f"Focus Mode is already active ({int(rem // 60)}m {int(rem % 60)}s remaining) and cannot be shortened or cancelled."
                )

        now = time_authority.now()
        self.active = True
        self.started_at_utc = now
        self.expires_at_utc = now + total_seconds
        self.duration_seconds = total_seconds
        self._started_monotonic = time.monotonic()
        self._has_monotonic_anchor = True
        await self._persist_state()
        logger.info(f"Focus Mode timer started for {hours}h {minutes}m ({total_seconds}s).")
        return self.get_status()

    async def clear(self):
        """Clears timer (for test isolation only)."""
        self._reset_in_memory()
        await self._persist_state()

    def get_status(self) -> Dict[str, Any]:
        active = self.is_focus_active()
        return {
            "active": active,
            "started_at_utc": self.started_at_utc if active else 0.0,
            "expires_at_utc": self.expires_at_utc if active else 0.0,
            "duration_seconds": self.duration_seconds if active else 0,
            "seconds_remaining": round(self.seconds_remaining(), 1) if active else 0.0,
        }


focus_timer_manager = FocusTimerManager()
