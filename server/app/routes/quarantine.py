"""
Lemon Quarantine & Strict Mode Endpoints.
"""
from typing import List
from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select, desc
from sqlalchemy.ext.asyncio import AsyncSession
from app.core.database import get_db
from app.core.security import time_authority
from app.models.db_models import QuarantineRecordModel, DomainChangeRequestModel
from app.models.schema import (
    QuarantineCreateRequest, QuarantineRecordDTO, DomainChangeRequestDTO,
    StrictModeStatusResponse, StrictModeEnableRequest, StrictModeVerifyRequest
)
from app.services.quarantine_manager import quarantine_manager
from app.services.domain_queue import domain_queue_manager
from app.services.strict_mode import strict_mode_manager

router = APIRouter(prefix="/api/v1/quarantine", tags=["Quarantine & Behavioural Control"])

@router.get("/status", response_model=List[QuarantineRecordDTO])
async def get_quarantines(db: AsyncSession = Depends(get_db)):
    await quarantine_manager.expire_quarantines()
    now = time_authority.now()
    stmt = select(QuarantineRecordModel).order_by(desc(QuarantineRecordModel.started_at_utc))
    res = await db.execute(stmt)
    records = res.scalars().all()
    return [
        QuarantineRecordDTO(
            id=r.id,
            target_type=r.target_type,
            target_value=r.target_value,
            duration_minutes=r.duration_minutes,
            started_at_utc=r.started_at_utc,
            expires_at_utc=r.expires_at_utc,
            remaining_seconds=max(0.0, r.expires_at_utc - now) if r.is_active else 0.0,
            is_active=r.is_active,
            reason=r.reason
        )
        for r in records
    ]

@router.post("", response_model=QuarantineRecordDTO)
async def create_quarantine(req: QuarantineCreateRequest):
    record = await quarantine_manager.add_quarantine(
        target_type=req.target_type,
        target_value=req.target_value,
        duration_minutes=req.duration_minutes,
        reason=req.reason
    )
    now = time_authority.now()
    return QuarantineRecordDTO(
        id=record.id,
        target_type=record.target_type,
        target_value=record.target_value,
        duration_minutes=record.duration_minutes,
        started_at_utc=record.started_at_utc,
        expires_at_utc=record.expires_at_utc,
        remaining_seconds=max(0.0, record.expires_at_utc - now),
        is_active=record.is_active,
        reason=record.reason
    )

@router.delete("/{quarantine_id}", response_model=QuarantineRecordDTO)
async def cancel_quarantine(quarantine_id: int, db: AsyncSession = Depends(get_db)):
    """
    Cancels an active quarantine.
    If Strict Mode is strictly locked, this action is rejected with HTTP 403 Forbidden.
    If already inactive or expired, this endpoint behaves idempotently.
    """
    record = await db.get(QuarantineRecordModel, quarantine_id)
    if not record:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Quarantine #{quarantine_id} not found"
        )

    if record.is_active:
        if await strict_mode_manager.is_strictly_locked():
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Strict Mode Active: Emergency unlock countdown required to cancel active quarantine"
            )
        record.is_active = False
        await db.commit()
        await db.refresh(record)
        await quarantine_manager.reload_from_db()

    now = time_authority.now()
    return QuarantineRecordDTO(
        id=record.id,
        target_type=record.target_type,
        target_value=record.target_value,
        duration_minutes=record.duration_minutes,
        started_at_utc=record.started_at_utc,
        expires_at_utc=record.expires_at_utc,
        remaining_seconds=0.0,
        is_active=record.is_active,
        reason=record.reason
    )

@router.get("/pending-requests", response_model=List[DomainChangeRequestDTO])
async def get_pending_change_requests(db: AsyncSession = Depends(get_db)):
    # Automatically apply any matured requests first
    await domain_queue_manager.apply_matured_requests()

    now = time_authority.now()
    stmt = select(DomainChangeRequestModel).order_by(desc(DomainChangeRequestModel.created_at_utc))
    res = await db.execute(stmt)
    records = res.scalars().all()
    return [
        DomainChangeRequestDTO(
            id=r.id,
            domain=r.domain,
            operation=r.operation,
            status=r.status,
            created_at_utc=r.created_at_utc,
            effective_at_utc=r.effective_at_utc,
            remaining_seconds=max(0.0, r.effective_at_utc - now) if r.status == "PENDING" else 0.0,
            created_timezone=r.created_timezone,
            can_cancel=(r.status == "PENDING")
        )
        for r in records
    ]

@router.post("/cancel-request/{request_id}")
async def cancel_pending_request(request_id: int):
    cancelled = await domain_queue_manager.cancel_request(request_id)
    if not cancelled:
        raise HTTPException(status_code=404, detail="Request not found or not in pending status")
    return {"success": True, "message": f"Change request #{request_id} successfully cancelled"}

# ----------------------------------------------------
# STRICT MODE
# ----------------------------------------------------
@router.get("/strict-mode", response_model=StrictModeStatusResponse)
async def get_strict_mode_status():
    config = await strict_mode_manager.get_config()
    now = time_authority.now()

    countdown_rem = 0.0
    if config.unlock_request_timestamp > 0:
        total_cd = config.unlock_delay_minutes * 60.0
        countdown_rem = max(0.0, (config.unlock_request_timestamp + total_cd) - now)

    emergency_rem = max(0.0, config.temporary_unlock_until - now)
    locked = await strict_mode_manager.is_strictly_locked()

    return StrictModeStatusResponse(
        is_enabled=config.is_enabled,
        is_locked=locked,
        unlock_delay_minutes=config.unlock_delay_minutes,
        unlock_request_timestamp=config.unlock_request_timestamp,
        temporary_unlock_until=config.temporary_unlock_until,
        countdown_remaining_seconds=countdown_rem,
        emergency_window_remaining_seconds=emergency_rem
    )

@router.post("/strict-mode/enable")
async def enable_strict_mode(req: StrictModeEnableRequest):
    success = await strict_mode_manager.enable_strict_mode(req.passcode)
    if not success:
        raise HTTPException(status_code=400, detail="Invalid passcode. Minimum 4 characters required.")
    return {"success": True, "message": "Strict Mode enabled with PBKDF2-HMAC-SHA256"}

@router.post("/strict-mode/verify")
async def verify_strict_mode_passcode(req: StrictModeVerifyRequest):
    verified = await strict_mode_manager.verify_passcode(req.passcode)
    return {"verified": verified}

@router.post("/strict-mode/emergency-countdown")
async def start_emergency_countdown(req: StrictModeVerifyRequest):
    success, msg, rem = await strict_mode_manager.start_emergency_countdown(req.passcode)
    if not success:
        raise HTTPException(status_code=403, detail=msg)
    return {"success": True, "message": msg, "countdown_seconds": rem}

@router.post("/strict-mode/emergency-unlock")
async def complete_emergency_unlock():
    success, msg, rem = await strict_mode_manager.complete_emergency_unlock()
    if not success:
        raise HTTPException(status_code=400, detail=msg)
    return {"success": True, "message": msg, "temporary_window_seconds": rem}

@router.post("/strict-mode/emergency-cancel")
async def cancel_emergency_countdown():
    cancelled = await strict_mode_manager.cancel_emergency_countdown()
    return {"success": cancelled, "message": "Emergency countdown cancelled"}

@router.post("/strict-mode/disable")
async def disable_strict_mode(req: StrictModeVerifyRequest):
    success, msg = await strict_mode_manager.disable_strict_mode(req.passcode)
    if not success:
        raise HTTPException(status_code=403, detail=msg)
    return {"success": True, "message": msg}
