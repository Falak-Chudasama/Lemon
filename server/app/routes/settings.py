"""
Lemon Configuration and Storage Settings Endpoints.
All persistent configuration is maintained in Lemon's local database.
"""
import json
from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy import select, text
from sqlalchemy.ext.asyncio import AsyncSession
from app.core.config import settings as default_cfg
from app.core.database import get_db
from app.core.security import time_authority
from app.models.db_models import SettingsModel
from app.models.schema import SettingsDTO, SettingsUpdateRequest, RetentionPolicyDTO
from app.services.normalizer import url_normalizer
from app.services.dns_engine import policy_engine
from app.services.strict_mode import strict_mode_manager

router = APIRouter(prefix="/api/v1/settings", tags=["Settings & Configuration"])

@router.get("", response_model=SettingsDTO)
async def get_settings(db: AsyncSession = Depends(get_db)):
    stmt = select(SettingsModel)
    res = await db.execute(stmt)
    records = res.scalars().all()
    kv = {r.key: json.loads(r.value) for r in records}

    return SettingsDTO(
        url_generalization_threshold_seconds=kv.get("url_generalization_threshold_seconds", default_cfg.URL_GENERALIZATION_THRESHOLD_SECONDS),
        tab_title_persistence_threshold_seconds=kv.get("tab_title_persistence_threshold_seconds", default_cfg.TAB_TITLE_PERSISTENCE_THRESHOLD_SECONDS),
        idle_timeout_seconds=kv.get("idle_timeout_seconds", default_cfg.IDLE_TIMEOUT_SECONDS),
        dns_protection_enabled=kv.get("dns_protection_enabled", True),
        block_threats_enabled=kv.get("block_threats_enabled", True),
        block_adult_enabled=kv.get("block_adult_enabled", False),
        block_ads_trackers_enabled=kv.get("block_ads_trackers_enabled", False),
        safe_search_enabled=kv.get("safe_search_enabled", True),
        youtube_restricted_enabled=kv.get("youtube_restricted_enabled", False),
        blackout_start=kv.get("blackout_start", f"{default_cfg.BLACKOUT_START_HOUR:02d}:{default_cfg.BLACKOUT_START_MINUTE:02d}"),
        blackout_end=kv.get("blackout_end", f"{default_cfg.BLACKOUT_END_HOUR:02d}:{default_cfg.BLACKOUT_END_MINUTE:02d}"),
        upstream_dns_primary=kv.get("upstream_dns_primary", default_cfg.UPSTREAM_DNS_PRIMARY),
        upstream_dns_secondary=kv.get("upstream_dns_secondary", default_cfg.UPSTREAM_DNS_SECONDARY),
        data_retention_days=kv.get("data_retention_days", 90),
        retention_policies=RetentionPolicyDTO(
            raw_events_days=default_cfg.RETENTION_RAW_EVENTS_DAYS,
            sessions_days=default_cfg.RETENTION_SESSIONS_DAYS,
            daily_aggregates_days=default_cfg.RETENTION_DAILY_AGGREGATES_DAYS,
            dns_queries_days=default_cfg.RETENTION_DNS_QUERIES_DAYS,
            quarantine_history_days=default_cfg.RETENTION_QUARANTINE_HISTORY_DAYS,
            audit_log_days=default_cfg.RETENTION_AUDIT_LOG_DAYS
        )
    )

@router.put("", response_model=SettingsDTO)
async def update_settings(req: SettingsUpdateRequest, db: AsyncSession = Depends(get_db)):
    if await strict_mode_manager.is_strictly_locked():
        raise HTTPException(
            status_code=403,
            detail="Settings modifications are locked by Strict Mode. Complete the 15-minute emergency countdown first."
        )

    now = time_authority.now()
    updates = req.model_dump(exclude_unset=True)

    for key, val in updates.items():
        existing = await db.get(SettingsModel, key)
        if existing:
            existing.value = json.dumps(val)
            existing.updated_at = now
        else:
            db.add(SettingsModel(key=key, value=json.dumps(val), updated_at=now))

        # Dynamically apply changes to running services
        if key == "url_generalization_threshold_seconds" and val is not None:
            url_normalizer.set_threshold(int(val))
        elif key == "block_threats_enabled" and val is not None:
            policy_engine.block_threats_enabled = bool(val)
        elif key == "block_adult_enabled" and val is not None:
            policy_engine.block_adult_enabled = bool(val)
        elif key == "block_ads_trackers_enabled" and val is not None:
            policy_engine.block_ads_trackers_enabled = bool(val)
        elif key == "safe_search_enabled" and val is not None:
            policy_engine.safe_search_enabled = bool(val)
        elif key == "youtube_restricted_enabled" and val is not None:
            policy_engine.youtube_restricted_enabled = bool(val)

    await db.commit()

    # Clear DNS caches, apply updated browser policies, and flush OS resolver cache
    from app.services.dns_server import dns_server
    from app.services.dns_windows import windows_dns_enforcer
    dns_server.cache.invalidate()
    try:
        await windows_dns_enforcer.apply_browser_policies(
            policy_engine.safe_search_enabled,
            policy_engine.youtube_restricted_enabled
        )
    except Exception:
        pass
    await windows_dns_enforcer.flush_dns_cache()

    return await get_settings(db)

@router.post("/integrity-check")
async def check_database_integrity(db: AsyncSession = Depends(get_db)):
    res = await db.execute(text("PRAGMA integrity_check;"))
    row = res.fetchone()
    status_str = row[0] if row else "unknown"
    return {
        "status": status_str,
        "is_ok": (status_str == "ok"),
        "timestamp_utc": time_authority.now()
    }

@router.post("/cleanup")
async def cleanup_old_records(db: AsyncSession = Depends(get_db)):
    now = time_authority.now()
    # Default 90 days retention for raw events
    retention_cutoff = now - (90 * 24 * 3600)
    del_stmt = text("DELETE FROM raw_events WHERE timestamp_utc < :cutoff")
    res = await db.execute(del_stmt, {"cutoff": retention_cutoff})
    await db.commit()
    return {"success": True, "deleted_raw_events": res.rowcount}
