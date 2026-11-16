"""
Lemon Blackout Manager — Mandatory DNS Protection Protocol.
Enforces non-bypassable DNS filtering between 23:00 and 06:00 local time daily.
"""
from datetime import datetime, time as dtime
import logging
from typing import Optional, Tuple
from app.core.config import settings

logger = logging.getLogger("lemon.blackout")

class BlackoutManager:
    def __init__(
        self,
        start_hour: int = settings.BLACKOUT_START_HOUR,
        start_minute: int = settings.BLACKOUT_START_MINUTE,
        end_hour: int = settings.BLACKOUT_END_HOUR,
        end_minute: int = settings.BLACKOUT_END_MINUTE,
    ):
        self.start_hour = start_hour
        self.start_minute = start_minute
        self.end_hour = end_hour
        self.end_minute = end_minute
        # Injectable clock override for controlled testing
        self._mock_datetime: Optional[datetime] = None

    def set_mock_time(self, dt: Optional[datetime]):
        """Sets a mock datetime for boundary condition testing."""
        self._mock_datetime = dt

    def clear_mock_time(self):
        """Clears the mock datetime override."""
        self._mock_datetime = None

    def get_current_local_time(self) -> datetime:
        """Returns the current local datetime or mock datetime if set."""
        if self._mock_datetime is not None:
            return self._mock_datetime
        return datetime.now().astimezone()

    def is_blackout_active(self) -> bool:
        """
        Determines whether the mandatory Blackout window is active.
        Handles overnight schedule crossing midnight (e.g. 23:00 to 06:00).
        """
        now = self.get_current_local_time()
        current_time = now.time()

        start = dtime(self.start_hour, self.start_minute)
        end = dtime(self.end_hour, self.end_minute)

        if start > end:
            # Crosses midnight: active if current_time >= 23:00 OR current_time < 06:00
            return current_time >= start or current_time < end
        else:
            # Same day window: e.g. 02:00 to 05:00
            return start <= current_time < end

    def get_blackout_info(self) -> dict:
        """Returns structured metadata about Blackout status."""
        active = self.is_blackout_active()
        return {
            "active": active,
            "start": f"{self.start_hour:02d}:{self.start_minute:02d}",
            "end": f"{self.end_hour:02d}:{self.end_minute:02d}",
            "message": (
                "Mandatory Blackout protection active. DNS firewall cannot be disabled."
                if active
                else "Blackout protection inactive. Scheduled from 23:00 to 06:00."
            )
        }

    def validate_dns_disable_request(self) -> Tuple[bool, Optional[dict]]:
        """
        Authoritative validation for any DNS disable attempt.
        If Blackout is active, returns (False, rejection_payload).
        Otherwise returns (True, None).
        """
        if self.is_blackout_active():
            info = self.get_blackout_info()
            rejection = {
                "success": False,
                "dns_enabled": True,
                "reason": "BLACKOUT_ACTIVE",
                "message": "DNS protection cannot be disabled during Blackout.",
                "blackout": info
            }
            logger.warning("DNS disable request REJECTED due to active Blackout.")
            return False, rejection
        return True, None

blackout_manager = BlackoutManager()
