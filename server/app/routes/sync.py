"""
Offline Sync & Health API Routes for Lemon (exact Cherry contract).
- `POST /api/sync`: idempotent batch replay + full MongoDB snapshot restore
- `GET /api/sync/snapshot`: read-only snapshot inspection
- `GET /api/system/health`: lightweight health probe used by Android SyncClient
"""
from datetime import datetime
from fastapi import APIRouter, HTTPException
from app.core.config import settings
from app.core.mongo import mongo_manager
from app.models.sync_models import SyncRequest, SyncResponse
from app.services.sync_service import sync_service

router = APIRouter(tags=["Sync"])


@router.get("/api/system/health")
async def sync_health():
    mongo_ok = await mongo_manager.is_healthy()
    return {
        "status": "healthy" if mongo_ok else "degraded",
        "service": "lemon",
        "version": "2.2.0",
        "mode": "sync_only" if settings.SYNC_ONLY_MODE else "desktop",
        "desktop_enforcement": bool(settings.ENABLE_DESKTOP_ENFORCEMENT and not settings.SYNC_ONLY_MODE),
        "database": "mongodb",
        "database_ok": mongo_ok,
        "server_time": datetime.utcnow().isoformat() + "Z",
    }


@router.post("/api/sync", response_model=SyncResponse)
@router.post("/api/sync/", response_model=SyncResponse, include_in_schema=False)
async def sync_operations(req: SyncRequest):
    mongo_ok = await mongo_manager.is_healthy()
    if not mongo_ok:
        raise HTTPException(status_code=503, detail="MongoDB is unavailable.")
    return await sync_service.process_sync(req)


@router.get("/api/sync/snapshot")
async def get_sync_snapshot():
    mongo_ok = await mongo_manager.is_healthy()
    if not mongo_ok:
        raise HTTPException(status_code=503, detail="MongoDB is unavailable.")
    snapshot = await sync_service.build_snapshot()
    return {
        "serverTime": datetime.utcnow().isoformat() + "Z",
        "snapshot": snapshot,
    }
