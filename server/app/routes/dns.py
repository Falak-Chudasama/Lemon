"""
Lemon DNS Firewall & Blackout API Endpoints.
"""
from typing import List, Optional
from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select, desc
from sqlalchemy.ext.asyncio import AsyncSession
from app.core.config import settings
from app.core.database import get_db
from app.core.security import time_authority
from app.models.db_models import DomainRuleModel, DnsQueryLogModel, SettingsModel, DomainChangeRequestModel
from app.models.schema import (
    DnsStatusResponse, DnsToggleResponse, BlackoutInfo,
    DomainRuleDTO, DomainRuleCreateRequest, DnsQueryLogDTO,
    DnsDesiredStateRequest, DnsDesiredStateResponse,
    PendingRemovalDTO, DomainChangeRequestDTO
)
from app.services.blackout_manager import blackout_manager
from app.services.dns_engine import policy_engine
from app.services.dns_server import dns_server
from app.services.domain_queue import domain_queue_manager
from app.services.quarantine_manager import quarantine_manager
from app.services.strict_mode import strict_mode_manager
from app.services.dns_windows import windows_dns_enforcer
from app.services.upstream_manager import upstream_manager
from pydantic import BaseModel

router = APIRouter(prefix="/api/v1/dns", tags=["DNS Firewall"])

# Global memory state for manual preference (defaults to False / OFF)
MANUAL_DNS_ENABLED = False

class UpstreamConfigRequest(BaseModel):
    shield_upstream_id: Optional[str] = None
    shield_upstream_custom: Optional[str] = None
    always_on_enabled: Optional[bool] = None
    always_on_upstream_id: Optional[str] = None
    always_on_upstream_custom: Optional[str] = None

@router.get("/upstreams")
async def get_upstreams():
    await upstream_manager.load_settings()
    return upstream_manager.get_status_payload()

@router.put("/upstreams")
async def update_upstreams(req: UpstreamConfigRequest):
    await upstream_manager.save_settings(
        shield_id=req.shield_upstream_id,
        shield_custom=req.shield_upstream_custom,
        always_on_enabled=req.always_on_enabled,
        always_on_id=req.always_on_upstream_id,
        always_on_custom=req.always_on_upstream_custom,
    )

    # Immediately apply to active network state
    if MANUAL_DNS_ENABLED or blackout_manager.is_blackout_active():
        # Local DNS is active on 127.0.0.6, resolving via shield upstream
        windows_dns_enforcer.set_adapter_dns(settings.DNS_HOST)
    else:
        if upstream_manager.always_on_enabled:
            always_info = upstream_manager.get_always_on_upstream_info()
            windows_dns_enforcer.set_adapter_dns(always_info["primary_ip"], always_info.get("secondary_ip"))
        else:
            windows_dns_enforcer.reset_adapter_dns_to_dhcp()

    return upstream_manager.get_status_payload()

@router.get("/status", response_model=DnsStatusResponse)
async def get_dns_status(db: AsyncSession = Depends(get_db)):
    await upstream_manager.load_settings()
    blackout_active = blackout_manager.is_blackout_active()

    # Effective protection is active if manual is on OR blackout is active
    effective = MANUAL_DNS_ENABLED or blackout_active

    # Counts
    user_rules_res = await db.execute(select(DomainRuleModel))
    rules = user_rules_res.scalars().all()
    allow_count = sum(1 for r in rules if r.rule_type == "ALLOW" and r.is_enabled)
    block_count = sum(1 for r in rules if r.rule_type == "BLOCK" and r.is_enabled)

    shield_info = upstream_manager.get_shield_upstream_info()
    always_info = upstream_manager.get_always_on_upstream_info()

    return DnsStatusResponse(
        dns_enabled=MANUAL_DNS_ENABLED,
        effective_protection_active=effective,
        blackout=BlackoutInfo(**blackout_manager.get_blackout_info()),
        quarantine_active=False,
        block_threats_enabled=policy_engine.block_threats_enabled,
        block_adult_enabled=policy_engine.block_adult_enabled,
        block_ads_trackers_enabled=policy_engine.block_ads_trackers_enabled,
        threats_count=len(policy_engine.threat_blocklist),
        adult_count=len(policy_engine.adult_blocklist),
        ads_trackers_count=len(policy_engine.ads_trackers_blocklist),
        user_blocklist_count=block_count,
        user_allowlist_count=allow_count,
        total_queries=dns_server.total_queries,
        blocked_queries=dns_server.blocked_queries,
        dns_resolver_listening=dns_server.is_running,
        dns_port=dns_server.port,
        upstream_primary=shield_info["primary_ip"],
        upstream_secondary=shield_info["secondary_ip"],
        shield_upstream=shield_info,
        always_on_enabled=upstream_manager.always_on_enabled,
        always_on_upstream=always_info
    )

@router.post("/enable", response_model=DnsToggleResponse)
async def enable_dns():
    global MANUAL_DNS_ENABLED
    await upstream_manager.load_settings()
    MANUAL_DNS_ENABLED = True
    if not dns_server.is_running:
        await dns_server.start()
    windows_dns_enforcer.set_adapter_dns(settings.DNS_HOST)

    shield_info = upstream_manager.get_shield_upstream_info()
    return DnsToggleResponse(
        success=True,
        dns_enabled=True,
        message=f"DNS Shield enabled on 127.0.0.6:53 with {shield_info['name']} upstream.",
        blackout=BlackoutInfo(**blackout_manager.get_blackout_info())
    )

@router.post("/disable", response_model=DnsToggleResponse)
async def disable_dns():
    global MANUAL_DNS_ENABLED
    await upstream_manager.load_settings()

    # 1. Authoritative Blackout check: Rejected if Blackout is active. No backdoor.
    allowed, rejection_payload = blackout_manager.validate_dns_disable_request()
    if not allowed and rejection_payload:
        return DnsToggleResponse(**rejection_payload)

    # 2. Strict mode check: Cannot disable while strictly locked. There is NO passcode backdoor to reverse.
    if await strict_mode_manager.is_strictly_locked():
        return DnsToggleResponse(
            success=False,
            dns_enabled=True,
            reason="STRICT_MODE_LOCKED",
            message="DNS settings are locked by Strict Mode. No passcode backdoor can reverse this.",
            blackout=BlackoutInfo(**blackout_manager.get_blackout_info())
        )

    MANUAL_DNS_ENABLED = False

    # Apply Always-On Upstream if enabled, otherwise reset to DHCP
    if upstream_manager.always_on_enabled:
        always_info = upstream_manager.get_always_on_upstream_info()
        windows_dns_enforcer.set_adapter_dns(always_info["primary_ip"], always_info.get("secondary_ip"))
        msg = f"DNS Shield paused. Baseline Always-On upstream active ({always_info['name']})."
    else:
        windows_dns_enforcer.reset_adapter_dns_to_dhcp()
        msg = "DNS protection disabled."

    return DnsToggleResponse(
        success=True,
        dns_enabled=False,
        message=msg,
        blackout=BlackoutInfo(**blackout_manager.get_blackout_info())
    )

@router.put("/state", response_model=DnsDesiredStateResponse)
async def set_dns_desired_state(req: DnsDesiredStateRequest):
    """
    Idempotently sets the desired DNS firewall state.
    Validates Blackout windows, active Quarantine, and Strict Mode locks before allowing disable.
    """
    global MANUAL_DNS_ENABLED
    blackout_info = BlackoutInfo(**blackout_manager.get_blackout_info())
    quarantine_active = quarantine_manager.is_any_quarantine_active()
    strict_locked = await strict_mode_manager.is_strictly_locked()

    # If already in desired state, return success idempotently
    if req.enabled == MANUAL_DNS_ENABLED:
        return DnsDesiredStateResponse(
            requested_enabled=req.enabled,
            current_enabled=MANUAL_DNS_ENABLED,
            success=True,
            blocked=False,
            reason=None,
            message="DNS protection is already in requested state.",
            blackout=blackout_info,
            quarantine_active=quarantine_active,
            strict_mode_active=strict_locked
        )

    # If requesting to ENABLE
    if req.enabled:
        MANUAL_DNS_ENABLED = True
        if not dns_server.is_running:
            await dns_server.start()
        windows_dns_enforcer.set_adapter_dns(settings.DNS_HOST)

        return DnsDesiredStateResponse(
            requested_enabled=True,
            current_enabled=True,
            success=True,
            blocked=False,
            reason=None,
            message="DNS protection enabled.",
            blackout=blackout_info,
            quarantine_active=quarantine_active,
            strict_mode_active=strict_locked
        )

    # If requesting to DISABLE: check Blackout, Quarantine, and Strict Mode
    allowed, rejection = blackout_manager.validate_dns_disable_request()
    if not allowed and rejection:
        return DnsDesiredStateResponse(
            requested_enabled=False,
            current_enabled=True,
            success=False,
            blocked=True,
            reason=rejection.get("reason", "BLACKOUT_ACTIVE"),
            message=rejection.get("message", "DNS cannot be disabled during mandatory Blackout."),
            blackout=blackout_info,
            quarantine_active=False,
            strict_mode_active=strict_locked
        )

    if strict_locked:
        return DnsDesiredStateResponse(
            requested_enabled=False,
            current_enabled=True,
            success=False,
            blocked=True,
            reason="STRICT_MODE_LOCKED",
            message="DNS settings are locked by Strict Mode. No passcode backdoor can reverse this.",
            blackout=blackout_info,
            quarantine_active=quarantine_active,
            strict_mode_active=True
        )

    # Checks passed -> disable
    MANUAL_DNS_ENABLED = False
    if upstream_manager.always_on_enabled:
        always_info = upstream_manager.get_always_on_upstream_info()
        windows_dns_enforcer.set_adapter_dns(always_info["primary_ip"], always_info.get("secondary_ip"))
        msg = f"DNS Shield paused. Baseline Always-On upstream active ({always_info['name']})."
    else:
        windows_dns_enforcer.reset_adapter_dns_to_dhcp()
        msg = "DNS protection disabled."

    return DnsDesiredStateResponse(
        requested_enabled=False,
        current_enabled=False,
        success=True,
        blocked=False,
        reason=None,
        message=msg,
        blackout=blackout_info,
        quarantine_active=quarantine_active,
        strict_mode_active=strict_locked
    )

@router.get("/blackout", response_model=BlackoutInfo)
async def get_blackout_status():
    return BlackoutInfo(**blackout_manager.get_blackout_info())

@router.get("/rules", response_model=List[DomainRuleDTO])
async def get_domain_rules(db: AsyncSession = Depends(get_db)):
    result = await db.execute(select(DomainRuleModel).order_by(desc(DomainRuleModel.updated_at)))
    rules = result.scalars().all()

    # Query pending 30-day removal requests
    now = time_authority.now()
    pending_stmt = select(DomainChangeRequestModel).where(
        DomainChangeRequestModel.status == "PENDING"
    )
    pending_res = await db.execute(pending_stmt)
    pending_requests = {r.domain: r for r in pending_res.scalars().all()}

    output = []
    for r in rules:
        pending_dto = None
        p_req = pending_requests.get(r.domain)
        if p_req:
            pending_dto = PendingRemovalDTO(
                request_id=p_req.id,
                operation=p_req.operation,
                effective_at_utc=p_req.effective_at_utc,
                seconds_remaining=max(0.0, p_req.effective_at_utc - now)
            )
        output.append(
            DomainRuleDTO(
                id=r.id,
                domain=r.domain,
                rule_type=r.rule_type,
                is_enabled=r.is_enabled,
                source=r.source,
                created_at=r.created_at,
                updated_at=r.updated_at,
                pending_removal=pending_dto
            )
        )
    return output

@router.post("/rules", response_model=DomainRuleDTO)
async def add_domain_rule(req: DomainRuleCreateRequest, db: AsyncSession = Depends(get_db)):
    if req.passcode != "150805":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Invalid authorization passcode. Passcode 150805 required to modify blocklist."
        )

    norm = policy_engine.normalize_domain(req.domain)
    if not norm:
        raise HTTPException(status_code=400, detail="Invalid domain name")

    if req.rule_type == "ALLOW":
        # Adding allow rule requires 30-day delay queue!
        success, msg, pending = await domain_queue_manager.queue_add_allow(norm)
        if not success:
            raise HTTPException(status_code=400, detail=msg)
        raise HTTPException(
            status_code=status.HTTP_202_ACCEPTED,
            detail=f"Allow rule for {norm} queued for 30-day review. Effective at {pending.effective_at_utc}"
        )

    # BLOCK rule can be added immediately
    now = time_authority.now()
    existing_stmt = select(DomainRuleModel).where(DomainRuleModel.domain == norm)
    res = await db.execute(existing_stmt)
    existing = res.scalar_one_or_none()
    if existing:
        existing.rule_type = "BLOCK"
        existing.is_enabled = True
        existing.updated_at = now
        await db.commit()
        await db.refresh(existing)
        target = existing
    else:
        new_rule = DomainRuleModel(
            domain=norm,
            rule_type="BLOCK",
            is_enabled=True,
            source="USER",
            created_at=now,
            updated_at=now
        )
        db.add(new_rule)
        await db.commit()
        await db.refresh(new_rule)
        target = new_rule

    # Refresh policy engine
    policy_engine.user_blocklist.add(norm)

    # Persist to MongoDB Basket Connection
    try:
        from app.core.mongo import get_mongo_db
        mongo_db = get_mongo_db()
        await mongo_db.domain_rules.update_one(
            {"domain": norm},
            {"$set": {
                "id": target.id,
                "domain": norm,
                "rule_type": "BLOCK",
                "is_enabled": True,
                "source": "USER",
                "created_at": target.created_at,
                "updated_at": target.updated_at
            }},
            upsert=True
        )
    except Exception as e:
        logger.warning(f"MongoDB domain rule sync warning: {e}")

    return DomainRuleDTO(
        id=target.id,
        domain=target.domain,
        rule_type=target.rule_type,
        is_enabled=target.is_enabled,
        source=target.source,
        created_at=target.created_at,
        updated_at=target.updated_at
    )

@router.delete("/rules/{rule_id}")
async def delete_domain_rule(rule_id: int, db: AsyncSession = Depends(get_db)):
    rule = await db.get(DomainRuleModel, rule_id)
    if not rule:
        raise HTTPException(status_code=404, detail="Rule not found")

    if rule.rule_type == "BLOCK":
        # Weakening rule: Queue 30-day waiting period!
        success, msg, pending = await domain_queue_manager.queue_remove_block(rule.domain)
        if not success:
            raise HTTPException(status_code=400, detail=msg)

        now = time_authority.now()
        # Also persist to MongoDB Basket Connection
        try:
            from app.core.mongo import get_mongo_db
            mongo_db = get_mongo_db()
            await mongo_db.domain_change_requests.update_one(
                {"domain": rule.domain, "status": "PENDING"},
                {"$set": {
                    "id": pending.id,
                    "domain": rule.domain,
                    "operation": "REMOVE_BLOCK",
                    "status": "PENDING",
                    "created_at_utc": pending.created_at_utc,
                    "effective_at_utc": pending.effective_at_utc
                }},
                upsert=True
            )
        except Exception as e:
            logger.warning(f"MongoDB queue sync warning: {e}")

        return {
            "queued": True,
            "message": "Block removal queued with mandatory 30-day waiting period.",
            "request_id": pending.id,
            "effective_at_utc": pending.effective_at_utc,
            "seconds_remaining": max(0.0, pending.effective_at_utc - now)
        }

    # ALLOW rules can be removed directly without delay
    await db.delete(rule)
    await db.commit()
    policy_engine.user_allowlist.discard(rule.domain)

    # Remove from MongoDB Basket Connection
    try:
        from app.core.mongo import get_mongo_db
        mongo_db = get_mongo_db()
        await mongo_db.domain_rules.delete_one({"domain": rule.domain})
    except Exception as e:
        logger.warning(f"MongoDB domain rule delete warning: {e}")

    return {"success": True, "message": f"Allow rule for {rule.domain} removed."}

# ----------------------------------------------------
# 30-DAY DOMAIN CHANGE REQUESTS & CANCELLATION
# ----------------------------------------------------
@router.get("/requests", response_model=List[DomainChangeRequestDTO])
async def get_domain_requests(db: AsyncSession = Depends(get_db)):
    """Returns all pending domain change requests governed by the 30-day delay queue."""
    now = time_authority.now()
    stmt = select(DomainChangeRequestModel).where(
        DomainChangeRequestModel.status == "PENDING"
    ).order_by(DomainChangeRequestModel.effective_at_utc.asc())
    res = await db.execute(stmt)
    records = res.scalars().all()
    return [
        DomainChangeRequestDTO(
            id=r.id,
            domain=r.domain,
            operation=r.operation,
            status=r.status,
            effective_at_utc=r.effective_at_utc,
            seconds_remaining=max(0.0, r.effective_at_utc - now)
        )
        for r in records
    ]

@router.post("/requests/{request_id}/cancel")
async def cancel_domain_request(request_id: int):
    """Cancels a pending 30-day removal request, keeping the domain strictly blocked."""
    success = await domain_queue_manager.cancel_request(request_id)
    if not success:
        raise HTTPException(status_code=404, detail="Pending request not found or already cancelled.")

    # Update MongoDB Basket Connection
    try:
        from app.core.mongo import get_mongo_db
        mongo_db = get_mongo_db()
        await mongo_db.domain_change_requests.update_one(
            {"id": request_id},
            {"$set": {"status": "CANCELLED", "resolved_at_utc": time_authority.now()}}
        )
    except Exception as e:
        logger.warning(f"MongoDB cancel request warning: {e}")

    return {
        "success": True,
        "message": "Domain removal cancelled. Domain remains strictly blocked."
    }

@router.get("/queries", response_model=List[DnsQueryLogDTO])
async def get_query_logs(
    limit: int = Query(50, ge=1, le=200),
    db: AsyncSession = Depends(get_db)
):
    stmt = select(DnsQueryLogModel).order_by(desc(DnsQueryLogModel.timestamp_utc)).limit(limit)
    res = await db.execute(stmt)
    records = res.scalars().all()
    return [
        DnsQueryLogDTO(
            id=r.id,
            timestamp_utc=r.timestamp_utc,
            domain=r.domain,
            query_type=r.query_type,
            decision=r.decision,
            reason=r.reason,
            client_ip=r.client_ip
        )
        for r in records
    ]
