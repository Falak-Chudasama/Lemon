"""
Lemon Domain Queue Manager.
Enforces the mandatory 30-day waiting period for weakening domain policy modifications.
"""
import time
import logging
from typing import List, Optional, Tuple
from sqlalchemy import select, update
from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import DomainChangeRequestModel, DomainRuleModel
from app.services.dns_engine import policy_engine

logger = logging.getLogger("lemon.domain_queue")

class DomainQueueManager:
    WAIT_DURATION_SECONDS = settings.THIRTY_DAY_DELAY_SECONDS  # 30 days = 2,592,000s

    async def queue_remove_block(self, raw_domain: str) -> Tuple[bool, str, Optional[DomainChangeRequestModel]]:
        """Queues the removal of an existing blocked domain with 30-day delay."""
        domain = policy_engine.normalize_domain(raw_domain)
        if not domain:
            return False, "Invalid domain format", None

        now = time_authority.now()
        effective_at = now + self.WAIT_DURATION_SECONDS

        async with AsyncSessionFactory() as session:
            # Check if domain is blocked
            rule_stmt = select(DomainRuleModel).where(
                DomainRuleModel.domain == domain,
                DomainRuleModel.rule_type == "BLOCK",
                DomainRuleModel.is_enabled == True
            )
            rule_res = await session.execute(rule_stmt)
            rule = rule_res.scalar_one_or_none()
            if not rule:
                return False, f"Domain {domain} is not currently blocked", None

            # Check if already pending
            pending_stmt = select(DomainChangeRequestModel).where(
                DomainChangeRequestModel.domain == domain,
                DomainChangeRequestModel.operation == "REMOVE_BLOCK",
                DomainChangeRequestModel.status == "PENDING"
            )
            pending_res = await session.execute(pending_stmt)
            existing = pending_res.scalar_one_or_none()
            if existing:
                return True, "Request already pending", existing

            req = DomainChangeRequestModel(
                domain=domain,
                operation="REMOVE_BLOCK",
                status="PENDING",
                created_at_utc=now,
                effective_at_utc=effective_at,
                created_timezone="Local",
                resolved_at_utc=None
            )
            session.add(req)
            await session.commit()
            await session.refresh(req)
            logger.info(f"Queued 30-day block removal for {domain}, effective at epoch {effective_at}")
            return True, "Block removal queued with mandatory 30-day waiting period", req

    async def queue_add_allow(self, raw_domain: str) -> Tuple[bool, str, Optional[DomainChangeRequestModel]]:
        """Queues the addition of an allowed domain with 30-day delay."""
        domain = policy_engine.normalize_domain(raw_domain)
        if not domain:
            return False, "Invalid domain format", None

        now = time_authority.now()
        effective_at = now + self.WAIT_DURATION_SECONDS

        async with AsyncSessionFactory() as session:
            # Check if domain is actively blocked
            rule_stmt = select(DomainRuleModel).where(
                DomainRuleModel.domain == domain,
                DomainRuleModel.rule_type == "BLOCK",
                DomainRuleModel.is_enabled == True
            )
            rule_res = await session.execute(rule_stmt)
            rule = rule_res.scalar_one_or_none()
            if rule:
                return False, f"Cannot allow {domain} while actively blocked. Queue removal of block first.", None

            # Check if already pending
            pending_stmt = select(DomainChangeRequestModel).where(
                DomainChangeRequestModel.domain == domain,
                DomainChangeRequestModel.operation == "ADD_ALLOW",
                DomainChangeRequestModel.status == "PENDING"
            )
            pending_res = await session.execute(pending_stmt)
            existing = pending_res.scalar_one_or_none()
            if existing:
                return True, "Request already pending", existing

            req = DomainChangeRequestModel(
                domain=domain,
                operation="ADD_ALLOW",
                status="PENDING",
                created_at_utc=now,
                effective_at_utc=effective_at,
                created_timezone="Local",
                resolved_at_utc=None
            )
            session.add(req)
            await session.commit()
            await session.refresh(req)
            logger.info(f"Queued 30-day allow addition for {domain}, effective at epoch {effective_at}")
            return True, "Allow addition queued with mandatory 30-day waiting period", req

    async def cancel_request(self, request_id: int) -> bool:
        """Cancels a pending request at any time to preserve protection."""
        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            stmt = select(DomainChangeRequestModel).where(
                DomainChangeRequestModel.id == request_id,
                DomainChangeRequestModel.status == "PENDING"
            )
            result = await session.execute(stmt)
            req = result.scalar_one_or_none()
            if req:
                req.status = "CANCELLED"
                req.resolved_at_utc = now
                await session.commit()
                logger.info(f"Cancelled domain change request #{request_id} for {req.domain}")
                return True
            return False

    async def apply_matured_requests(self) -> int:
        """Evaluates and applies all requests whose 30-day waiting period has elapsed."""
        now = time_authority.now()
        applied_count = 0
        async with AsyncSessionFactory() as session:
            stmt = select(DomainChangeRequestModel).where(
                DomainChangeRequestModel.status == "PENDING",
                DomainChangeRequestModel.effective_at_utc <= now
            )
            result = await session.execute(stmt)
            matured = result.scalars().all()

            for req in matured:
                if req.operation == "REMOVE_BLOCK":
                    rule_stmt = select(DomainRuleModel).where(
                        DomainRuleModel.domain == req.domain,
                        DomainRuleModel.rule_type == "BLOCK"
                    )
                    r_res = await session.execute(rule_stmt)
                    rule = r_res.scalar_one_or_none()
                    if rule:
                        await session.delete(rule)
                    req.status = "APPLIED"
                    req.resolved_at_utc = now
                    applied_count += 1
                elif req.operation == "ADD_ALLOW":
                    # Check no active block conflict
                    rule_stmt = select(DomainRuleModel).where(
                        DomainRuleModel.domain == req.domain,
                        DomainRuleModel.rule_type == "BLOCK",
                        DomainRuleModel.is_enabled == True
                    )
                    r_res = await session.execute(rule_stmt)
                    if not r_res.scalar_one_or_none():
                        new_rule = DomainRuleModel(
                            domain=req.domain,
                            rule_type="ALLOW",
                            is_enabled=True,
                            source="USER",
                            created_at=req.created_at_utc,
                            updated_at=now
                        )
                        session.add(new_rule)
                        req.status = "APPLIED"
                        req.resolved_at_utc = now
                        applied_count += 1
                    else:
                        req.status = "REJECTED"
                        req.resolved_at_utc = now

            await session.commit()

        if applied_count > 0:
            await policy_engine.load_from_db()
            try:
                from app.services.dns_server import dns_server
                dns_server.cache.invalidate()
            except Exception:
                pass
        return applied_count

domain_queue_manager = DomainQueueManager()
