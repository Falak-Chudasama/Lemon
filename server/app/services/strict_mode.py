"""
Lemon Strict Mode Manager.
Protects sensitive settings behind PBKDF2-HMAC-SHA256 with 15-minute countdown
and 10-minute temporary unlock windows.
"""
import time
import logging
from typing import Optional, Tuple
from sqlalchemy import select
from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority, hash_passcode, verify_passcode
from app.models.db_models import StrictModeModel

logger = logging.getLogger("lemon.strict_mode")

class StrictModeManager:
    async def get_config(self) -> StrictModeModel:
        async with AsyncSessionFactory() as session:
            model = await session.get(StrictModeModel, 1)
            if not model:
                model = StrictModeModel(
                    id=1,
                    is_enabled=False,
                    passcode_hash=None,
                    passcode_salt=None,
                    unlock_delay_minutes=settings.STRICT_MODE_COUNTDOWN_MINUTES,
                    unlock_request_timestamp=0.0,
                    temporary_unlock_until=0.0,
                    updated_at=time_authority.now()
                )
                session.add(model)
                await session.commit()
                await session.refresh(model)
            return model

    async def is_strictly_locked(self) -> bool:
        """
        Returns True if Strict Mode is enabled and NOT currently in an active temporary unlock window.
        """
        config = await self.get_config()
        if not config.is_enabled:
            return False
        now = time_authority.now()
        if now < config.temporary_unlock_until:
            return False  # Temporarily unlocked
        return True

    async def enable_strict_mode(self, passcode: str) -> bool:
        """Enables strict mode with a new PBKDF2 hashed passcode."""
        if not passcode or len(passcode) < 4:
            return False
        hash_hex, salt_hex = hash_passcode(passcode)
        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            config = await session.get(StrictModeModel, 1)
            if config:
                config.is_enabled = True
                config.passcode_hash = hash_hex
                config.passcode_salt = salt_hex
                config.unlock_request_timestamp = 0.0
                config.temporary_unlock_until = 0.0
                config.updated_at = now
                await session.commit()
                logger.info("Strict Mode enabled successfully.")
                return True
        return False

    async def verify_passcode(self, input_passcode: str) -> bool:
        """Verifies the passcode against the stored hash."""
        config = await self.get_config()
        if not config.is_enabled or not config.passcode_hash or not config.passcode_salt:
            return False
        return verify_passcode(input_passcode, config.passcode_hash, config.passcode_salt)

    async def start_emergency_countdown(self, passcode: str) -> Tuple[bool, str, float]:
        """
        Verifies passcode and initiates the 15-minute countdown.
        Returns (success, message, remaining_seconds).
        """
        if not await self.verify_passcode(passcode):
            return False, "Invalid passcode", 0.0

        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            config = await session.get(StrictModeModel, 1)
            if config:
                config.unlock_request_timestamp = now
                config.temporary_unlock_until = 0.0
                config.updated_at = now
                await session.commit()
                total_countdown = config.unlock_delay_minutes * 60.0
                logger.info(f"Strict Mode emergency countdown started: {total_countdown}s")
                return True, "Emergency countdown initiated", total_countdown
        return False, "Failed to start countdown", 0.0

    async def complete_emergency_unlock(self) -> Tuple[bool, str, float]:
        """
        Checks if the 15-minute countdown has elapsed.
        If matured, activates the 10-minute temporary modification window.
        """
        config = await self.get_config()
        if not config.is_enabled:
            return False, "Strict Mode is not enabled", 0.0

        if config.unlock_request_timestamp <= 0:
            return False, "No unlock countdown is currently in progress", 0.0

        now = time_authority.now()
        required_delay = config.unlock_delay_minutes * 60.0
        elapsed = now - config.unlock_request_timestamp

        if elapsed < required_delay:
            remaining = required_delay - elapsed
            return False, f"Countdown still active. {int(remaining)} seconds remaining.", remaining

        # Countdown matured: grant 10-minute temporary window
        temporary_window = now + (settings.STRICT_MODE_TEMPORARY_WINDOW_MINUTES * 60.0)
        async with AsyncSessionFactory() as session:
            model = await session.get(StrictModeModel, 1)
            if model:
                model.temporary_unlock_until = temporary_window
                model.unlock_request_timestamp = 0.0
                model.updated_at = now
                await session.commit()
                logger.info("Strict Mode temporary unlock window activated for 10 minutes.")
                return True, "Temporary modification window granted for 10 minutes", (settings.STRICT_MODE_TEMPORARY_WINDOW_MINUTES * 60.0)
        return False, "Failed to activate temporary window", 0.0

    async def cancel_emergency_countdown(self) -> bool:
        """Cancels an in-progress countdown to re-arm strict protection immediately."""
        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            config = await session.get(StrictModeModel, 1)
            if config:
                config.unlock_request_timestamp = 0.0
                config.temporary_unlock_until = 0.0
                config.updated_at = now
                await session.commit()
                logger.info("Strict Mode countdown cancelled.")
                return True
        return False

    async def disable_strict_mode(self, passcode: str) -> Tuple[bool, str]:
        """Disables strict mode completely if currently in emergency window and passcode matches."""
        if not await self.verify_passcode(passcode):
            return False, "Invalid passcode"

        config = await self.get_config()
        now = time_authority.now()
        if now >= config.temporary_unlock_until:
            return False, "Cannot disable Strict Mode without an active temporary modification window."

        async with AsyncSessionFactory() as session:
            model = await session.get(StrictModeModel, 1)
            if model:
                model.is_enabled = False
                model.passcode_hash = None
                model.passcode_salt = None
                model.unlock_request_timestamp = 0.0
                model.temporary_unlock_until = 0.0
                model.updated_at = now
                await session.commit()
                logger.info("Strict Mode completely disabled.")
                return True, "Strict Mode disabled"
        return False, "Database error"

strict_mode_manager = StrictModeManager()
