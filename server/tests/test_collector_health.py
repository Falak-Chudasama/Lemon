"""
Tests for Collector Health Tracking and Heartbeats.
Validates state transitions (CONNECTED, STALE, IDLE_SUSPENDED, DISCONNECTED) and metrics.
"""
import pytest
from httpx import AsyncClient
from app.services.collector_tracker import collector_tracker
from app.core.security import time_authority

@pytest.mark.asyncio
async def test_collector_heartbeat_and_status(client: AsyncClient):
    # 1. Send heartbeat for native collector
    hb_res = await client.post("/api/v1/activity/heartbeat", json={
        "collector": "native-windows-collector",
        "collector_type": "native_windows"
    })
    assert hb_res.status_code == 200
    assert hb_res.json()["status"] == "HEALTHY"

    # 2. Query system collectors endpoint
    coll_res = await client.get("/api/v1/system/collectors")
    assert coll_res.status_code == 200
    collectors = coll_res.json()
    assert len(collectors) >= 1
    native_c = next((c for c in collectors if c["collector_id"] == "native-windows-collector"), None)
    assert native_c is not None
    assert native_c["status"] == "CONNECTED"
    assert native_c["collector_type"] == "native_windows"

    # 3. Ingest an event and verify event counts increase
    now = time_authority.now()
    ingest_res = await client.post("/api/v1/activity/ingest", json=[{
        "timestamp_utc": now,
        "event_type": "WINDOW_FOCUS",
        "collector": "native-windows-collector",
        "app_name": "notepad.exe"
    }])
    assert ingest_res.status_code == 200

    coll_res2 = await client.get("/api/v1/system/collectors")
    native_c2 = next((c for c in coll_res2.json() if c["collector_id"] == "native-windows-collector"), None)
    assert native_c2 is not None
    assert native_c2["total_events_ingested"] >= 1
    assert native_c2["last_event_type"] == "WINDOW_FOCUS"

@pytest.mark.asyncio
async def test_chromium_mv3_idle_suspended_state(client: AsyncClient):
    # Register chromium extension
    hb_res = await client.post("/api/v1/activity/heartbeat", json={
        "collector": "chromium-extension",
        "collector_type": "browser_extension"
    })
    assert hb_res.status_code == 200

    # Simulate passing 150 seconds (past 60s active threshold, but within 600s idle timeout)
    state = collector_tracker._collectors.get("chromium-extension")
    assert state is not None
    state["last_heartbeat_utc"] = time_authority.now() - 150.0
    state["last_seen_utc"] = time_authority.now() - 150.0

    # Re-evaluate status
    coll_list = collector_tracker.get_all_collectors()
    chrome_c = next((c for c in coll_list if c["collector_id"] == "chromium-extension"), None)
    assert chrome_c is not None
    # Because browser extension elapsed is 150s (< 600s), it is IDLE_SUSPENDED
    assert chrome_c["status"] == "IDLE_SUSPENDED"
