"""
Integration tests for Lemon Desktop API Endpoints.
"""
from datetime import datetime
import pytest
from httpx import AsyncClient, ASGITransport
from app.main import app
from app.core.database import init_db, AsyncSessionFactory
from app.models.db_models import StrictModeModel
from app.services.blackout_manager import blackout_manager
from app.services.quarantine_manager import quarantine_manager

@pytest.fixture(autouse=True)
async def setup_test_environment():
    await init_db()
    async with AsyncSessionFactory() as session:
        cfg = await session.get(StrictModeModel, 1)
        if cfg:
            cfg.is_enabled = False
            cfg.temporary_unlock_until = 0.0
            await session.commit()
    quarantine_manager._active_domain_quarantines.clear()
    quarantine_manager._active_app_quarantines.clear()
    yield

@pytest.mark.asyncio
async def test_system_health():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        res = await client.get("/api/v1/system/health")
        assert res.status_code == 200
        data = res.json()
        assert data["status"] == "healthy"
        assert data["service"] == "lemon-desktop"
        assert "database_ok" in data

@pytest.mark.asyncio
async def test_dns_status_and_blackout_rejection():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        # 1. Fetch initial DNS status
        res = await client.get("/api/v1/dns/status")
        assert res.status_code == 200
        data = res.json()
        assert "dns_enabled" in data
        assert "threats_count" in data

        # 2. Simulate daytime: disable succeeds (ensure test isolation)
        quarantine_manager._active_domain_quarantines.clear()
        quarantine_manager._active_app_quarantines.clear()
        blackout_manager.set_mock_time(datetime(2026, 11, 15, 14, 0, 0))
        dis_res = await client.post("/api/v1/dns/disable")
        assert dis_res.status_code == 200
        dis_data = dis_res.json()
        assert dis_data["success"] is True

        # 3. Simulate Blackout (23:30): disable MUST be rejected
        blackout_manager.set_mock_time(datetime(2026, 11, 15, 23, 30, 0))
        dis_rej_res = await client.post("/api/v1/dns/disable")
        assert dis_rej_res.status_code == 200
        rej_data = dis_rej_res.json()
        assert rej_data["success"] is False
        assert rej_data["dns_enabled"] is True
        assert rej_data["reason"] == "BLACKOUT_ACTIVE"
        assert rej_data["blackout"]["active"] is True

@pytest.mark.asyncio
async def test_activity_ingestion_and_today_summary():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        t0 = 1731670000.0

        # Ingest App Focus
        evt = {
            "event_type": "APP_FOREGROUND",
            "timestamp_utc": t0,
            "app_name": "Visual Studio Code",
            "process_name": "code.exe",
            "window_title": "activity.py - lemon",
            "virtual_desktop": "Desktop 1"
        }
        ing_res = await client.post("/api/v1/activity/ingest", json=evt)
        assert ing_res.status_code == 200
        assert ing_res.json()["success"] is True

        # Ingest next event 60 seconds later to close session
        evt2 = {
            "event_type": "APP_FOREGROUND",
            "timestamp_utc": t0 + 60.0,
            "app_name": "Google Chrome",
            "process_name": "chrome.exe",
            "window_title": "YouTube - Chrome",
            "url": "https://www.youtube.com/shorts/test12345",
            "virtual_desktop": "Desktop 1"
        }
        ing_res2 = await client.post("/api/v1/activity/ingest", json=evt2)
        assert ing_res2.status_code == 200

        # Ingest third event to close Chrome session
        evt3 = {
            "event_type": "APP_BACKGROUND",
            "timestamp_utc": t0 + 120.0,
            "process_name": "chrome.exe"
        }
        await client.post("/api/v1/activity/ingest", json=evt3)

        # Retrieve sessions
        sess_res = await client.get("/api/v1/activity/sessions")
        assert sess_res.status_code == 200
        sessions = sess_res.json()
        assert len(sessions) >= 2

@pytest.mark.asyncio
async def test_settings_persistence_and_integrity():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        # Get settings
        res = await client.get("/api/v1/settings")
        assert res.status_code == 200
        data = res.json()
        assert "url_generalization_threshold_seconds" in data

        # Update threshold to 420
        up_res = await client.put("/api/v1/settings", json={"url_generalization_threshold_seconds": 420})
        assert up_res.status_code == 200
        assert up_res.json()["url_generalization_threshold_seconds"] == 420

        # Run integrity check
        integ_res = await client.post("/api/v1/settings/integrity-check")
        assert integ_res.status_code == 200
        assert integ_res.json()["is_ok"] is True
