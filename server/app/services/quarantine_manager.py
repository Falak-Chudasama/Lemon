"""
Lemon Quarantine Manager.
Implements timed domain and application restrictions with monotonic duration enforcement.
"""
import time
import logging
from typing import List, Optional, Set
from sqlalchemy import select, update
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import QuarantineRecordModel
from app.services.dns_engine import policy_engine

logger = logging.getLogger("lemon.quarantine")

class QuarantineManager:
    def __init__(self):
        self._active_domain_quarantines: Set[str] = set()
        self._active_app_quarantines: Set[str] = set()

    async def reload_from_db(self):
        """Loads and reconciles active quarantines from the database."""
        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            stmt = select(QuarantineRecordModel).where(
                QuarantineRecordModel.is_active == True
            )
            result = await session.execute(stmt)
            records = result.scalars().all()

            self._active_domain_quarantines.clear()
            self._active_app_quarantines.clear()

            for rec in records:
                if now >= rec.expires_at_utc:
                    rec.is_active = False
                else:
                    if rec.target_type == "DOMAIN":
                        norm = policy_engine.normalize_domain(rec.target_value)
                        if norm:
                            self._active_domain_quarantines.add(norm)
                    elif rec.target_type == "APP":
                        self._active_app_quarantines.add(rec.target_value.lower())

            await session.commit()

    def is_domain_quarantined(self, domain: str) -> bool:
        if not self._active_domain_quarantines or not domain:
            return False
        norm = policy_engine.normalize_domain(domain)
        if not norm:
            norm = domain.strip().rstrip(".").lower()
        if norm in self._active_domain_quarantines:
            return True
        dot_idx = norm.find(".")
        while dot_idx >= 0:
            parent = norm[dot_idx + 1:]
            if parent in self._active_domain_quarantines:
                return True
            dot_idx = norm.find(".", dot_idx + 1)
        return False

    def is_app_quarantined(self, app_name: str) -> bool:
        if not app_name or not self._active_app_quarantines:
            return False
        return app_name.strip().lower() in self._active_app_quarantines

    def is_any_quarantine_active(self) -> bool:
        return bool(self._active_domain_quarantines or self._active_app_quarantines)

    async def add_quarantine(
        self,
        target_type: str,
        target_value: str,
        duration_minutes: int,
        reason: Optional[str] = "Personal Focus Protocol"
    ) -> QuarantineRecordModel:
        now = time_authority.now()
        expires = now + (duration_minutes * 60)

        record = QuarantineRecordModel(
            target_type=target_type.upper(),
            target_value=target_value.strip(),
            duration_minutes=duration_minutes,
            started_at_utc=now,
            expires_at_utc=expires,
            is_active=True,
            reason=reason
        )

        async with AsyncSessionFactory() as session:
            session.add(record)
            await session.commit()
            await session.refresh(record)

        if record.target_type == "DOMAIN":
            norm = policy_engine.normalize_domain(record.target_value)
            if norm:
                self._active_domain_quarantines.add(norm)
                try:
                    from app.services.dns_server import dns_server
                    dns_server.cache.invalidate(norm)
                except Exception:
                    pass
                try:
                    from app.services.dns_windows import windows_dns_enforcer
                    await windows_dns_enforcer.flush_dns_cache()
                except Exception:
                    pass
        elif record.target_type == "APP":
            self._active_app_quarantines.add(record.target_value.lower())

        logger.info(f"Quarantine added for {target_type} '{target_value}' for {duration_minutes}m")
        return record

    async def expire_quarantines(self):
        """Background maintenance to retire expired quarantines."""
        await self.reload_from_db()

quarantine_manager = QuarantineManager()
