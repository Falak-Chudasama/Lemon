"""
Lemon WebSocket Real-Time Activity and Telemetry Stream.
"""
import asyncio
import json
import logging
from fastapi import APIRouter, WebSocket, WebSocketDisconnect
from app.core.security import time_authority
from app.services.activity_service import activity_engine
from app.services.blackout_manager import blackout_manager
from app.services.dns_server import dns_server

logger = logging.getLogger("lemon.websocket")
router = APIRouter(prefix="/api/v1/ws", tags=["WebSocket"])

@router.websocket("/live")
async def live_activity_stream(websocket: WebSocket):
    await websocket.accept()
    try:
        while True:
            cur = activity_engine.current_session
            now = time_authority.now()
            cur_active_secs = 0.0
            if cur:
                cur_active_secs = max(0.0, now - cur["start_utc"])

            payload = {
                "timestamp_utc": now,
                "current_app": cur["app_name"] if cur else "Idle / None",
                "process_name": cur["process_name"] if cur else None,
                "window_title": cur["window_title"] if cur else None,
                "domain": cur["domain"] if cur else None,
                "normalized_url": cur["normalized_url"] if cur else None,
                "tab_title": cur["tab_title"] if cur else None,
                "session_active_seconds": round(cur_active_secs, 1),
                "is_user_idle": activity_engine.is_user_idle,
                "dns_protection_enabled": True,
                "blackout_active": blackout_manager.is_blackout_active(),
            }
            await websocket.send_text(json.dumps(payload))
            await asyncio.sleep(1.5)
    except WebSocketDisconnect:
        logger.debug("Live WebSocket client disconnected.")
    except Exception as e:
        logger.debug(f"WebSocket stream terminated: {e}")
