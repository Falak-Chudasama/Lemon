"""
Shared pytest configuration and fixtures for Lemon Desktop.
"""
import os
os.environ["LEMON_TEST_MODE"] = "1"
from datetime import datetime
import pytest
from httpx import AsyncClient, ASGITransport
from app.main import app
from sqlalchemy import text
from app.core.database import init_db, AsyncSessionFactory
from app.models.db_models import StrictModeModel
from app.services.blackout_manager import blackout_manager
from app.services.focus_timer import focus_timer_manager
from app.services.quarantine_manager import quarantine_manager
import app.routes.dns as dns_route_module

@pytest.fixture(autouse=True)
async def setup_test_environment():
    await init_db()
    dns_route_module.MANUAL_DNS_ENABLED = True
    await focus_timer_manager.clear()
    async with AsyncSessionFactory() as session:
        cfg = await session.get(StrictModeModel, 1)
        if cfg:
            cfg.is_enabled = False
            cfg.temporary_unlock_until = 0.0
            cfg.unlock_request_timestamp = 0.0
        await session.execute(text("DELETE FROM raw_events;"))
        await session.execute(text("DELETE FROM activity_sessions;"))
        await session.execute(text("DELETE FROM quarantine_records;"))
        await session.commit()
    quarantine_manager._active_domain_quarantines.clear()
    quarantine_manager._active_app_quarantines.clear()
    blackout_manager.clear_mock_time()
    yield

@pytest.fixture
async def client():
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        yield ac
