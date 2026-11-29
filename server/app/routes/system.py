"""
Lemon System Health, Status, Collectors & Retention Endpoints.
"""
import sys
import socket
from datetime import datetime, timezone
from typing import List
from fastapi import APIRouter, Depends
from sqlalchemy import select, func
from sqlalchemy.ext.asyncio import AsyncSession
from app.core.config import settings
from app.core.database import get_db
from app.core.security import time_authority
from app.models.db_models import RawEventModel, ActivitySessionModel, DailyAggregateModel
from app.models.schema import (
    SystemHealthResponse, SystemStatusResponse,
    CollectorHealthDTO, RetentionStatusResponse, RetentionPolicyDTO
)
from app.services.blackout_manager import blackout_manager
from app.services.strict_mode import strict_mode_manager
from app.services.quarantine_manager import quarantine_manager
from app.services.dns_server import dns_server
from app.services.collector_tracker import collector_tracker

router = APIRouter(prefix="/api/v1/system", tags=["System"])
START_TIME = time_authority.now()

@router.get("/health", response_model=SystemHealthResponse)
async def get_health():
    db_ok = True
    blackout_active = blackout_manager.is_blackout_active()
    strict_locked = await strict_mode_manager.is_strictly_locked()

    return SystemHealthResponse(
        status="healthy",
        database_ok=db_ok,
        dns_service_ok=dns_server.is_running,
        blackout_active=blackout_active,
        strict_mode_active=strict_locked,
        timestamp_utc=time_authority.now()
    )

@router.get("/status", response_model=SystemStatusResponse)
async def get_status(db: AsyncSession = Depends(get_db)):
    now = time_authority.now()
    uptime = now - START_TIME

    # Check db file size
    db_size = 0
    if settings.DATABASE_PATH.exists():
        db_size = settings.DATABASE_PATH.stat().st_size

    strict_locked = await strict_mode_manager.is_strictly_locked()
    collectors_list = collector_tracker.get_all_collectors()
    connected_ids = [c["collector_id"] for c in collectors_list if c.get("status") in ("CONNECTED", "IDLE_SUSPENDED")]

    import app.routes.dns as dns_routes

    return SystemStatusResponse(
        status="running",
        hostname=socket.gethostname(),
        platform=sys.platform,
        uptime_seconds=round(uptime, 1),
        database_size_bytes=db_size,
        dns_protection_enabled=bool(dns_routes.MANUAL_DNS_ENABLED),
        blackout_active=blackout_manager.is_blackout_active(),
        quarantine_active=quarantine_manager.is_any_quarantine_active(),
        strict_mode_active=strict_locked,
        connected_collectors=connected_ids,
        collectors=collectors_list
    )

@router.get("/collectors", response_model=List[CollectorHealthDTO])
async def get_collectors():
    """Returns real-time health and status of all registered activity collectors."""
    return collector_tracker.get_all_collectors()

@router.get("/retention", response_model=RetentionStatusResponse)
async def get_retention_status(db: AsyncSession = Depends(get_db)):
    """
    Exposes Lemon's tiered retention policies and the earliest available records
    across raw events, activity sessions, and daily aggregates.
    """
    now = time_authority.now()
    now_dt = datetime.fromtimestamp(now, tz=timezone.utc)

    # 1. Earliest raw event
    raw_res = await db.execute(select(func.min(RawEventModel.timestamp_utc)))
    min_raw = raw_res.scalar_one_or_none()
    min_raw_iso = datetime.fromtimestamp(min_raw, tz=timezone.utc).isoformat() if min_raw is not None else None

    # 2. Earliest session
    sess_res = await db.execute(select(func.min(ActivitySessionModel.start_utc)))
    min_sess = sess_res.scalar_one_or_none()
    min_sess_iso = datetime.fromtimestamp(min_sess, tz=timezone.utc).isoformat() if min_sess is not None else None

    # 3. Earliest daily aggregate date
    agg_res = await db.execute(select(func.min(DailyAggregateModel.date_str)))
    min_agg_date = agg_res.scalar_one_or_none()

    policies = RetentionPolicyDTO(
        raw_events_days=settings.RETENTION_RAW_EVENTS_DAYS,
        sessions_days=settings.RETENTION_SESSIONS_DAYS,
        daily_aggregates_days=settings.RETENTION_DAILY_AGGREGATES_DAYS,
        dns_queries_days=settings.RETENTION_DNS_QUERIES_DAYS,
        quarantine_history_days=settings.RETENTION_QUARANTINE_HISTORY_DAYS,
        audit_log_days=settings.RETENTION_AUDIT_LOG_DAYS
    )

    return RetentionStatusResponse(
        policies=policies,
        earliest_raw_event_utc=min_raw,
        earliest_raw_event_iso=min_raw_iso,
        earliest_session_utc=min_sess,
        earliest_session_iso=min_sess_iso,
        earliest_aggregate_date=min_agg_date,
        current_time_utc=now,
        current_time_iso=now_dt.isoformat()
    )
