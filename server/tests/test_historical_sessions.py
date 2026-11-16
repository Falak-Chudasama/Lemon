"""
Tests for Historical Activity Sessions Endpoint: GET /api/v1/activity/sessions
Validates keyset pagination, legacy offset support, termination reasons, and filters.
"""
import pytest
from httpx import AsyncClient
from app.core.database import AsyncSessionFactory
from app.models.db_models import ActivitySessionModel

@pytest.mark.asyncio
async def test_historical_sessions_pagination_and_termination_reasons(client: AsyncClient):
    base_time = 1700100000.0

    # 1. Seed distinct session records with varying termination reasons
    async with AsyncSessionFactory() as session:
        for i in range(12):
            term_reason = "NORMAL_TRANSITION" if i % 3 == 0 else ("IDLE_TIMEOUT" if i % 3 == 1 else "SHUTDOWN")
            app_name = "Code.exe" if i % 2 == 0 else "chrome.exe"
            domain = "github.com" if app_name == "chrome.exe" else None
            sess = ActivitySessionModel(
                app_name=app_name,
                window_title=f"Session #{i}",
                domain=domain,
                normalized_url="https://github.com/basket" if domain else None,
                start_utc=base_time + (i * 120),
                end_utc=base_time + ((i + 1) * 120),
                duration_seconds=120.0,
                collector="native-windows-collector",
                category="Development" if app_name == "Code.exe" else "Browsing",
                is_closed=True,
                termination_reason=term_reason
            )
            session.add(sess)
        await session.commit()

    # 2. Test Keyset Cursor Pagination
    cursor = None
    all_sessions = []
    pages = 0

    while True:
        params = {"limit": 4}
        if cursor:
            params["cursor"] = cursor

        res = await client.get("/api/v1/activity/sessions", params=params)
        assert res.status_code == 200
        page = res.json()
        items = page["items"]
        all_sessions.extend(items)
        pages += 1

        if not page["has_more"]:
            assert page["next_cursor"] is None
            break
        cursor = page["next_cursor"]
        assert cursor is not None

    assert pages >= 3
    # Check that termination_reason is present in all sessions
    assert len(all_sessions) >= 12
    reasons = {s["termination_reason"] for s in all_sessions}
    assert "NORMAL_TRANSITION" in reasons
    assert "IDLE_TIMEOUT" in reasons
    assert "SHUTDOWN" in reasons

    # 3. Test Backward Compatible Offset Pagination
    legacy_res = await client.get("/api/v1/activity/sessions", params={"offset": 2, "limit": 3})
    assert legacy_res.status_code == 200
    legacy_list = legacy_res.json()
    assert isinstance(legacy_list, list)
    assert len(legacy_list) == 3

    # 4. Test Filtering by start_utc / end_utc
    range_res = await client.get("/api/v1/activity/sessions", params={
        "start_utc": base_time + 120,
        "end_utc": base_time + 600,
        "limit": 50
    })
    assert range_res.status_code == 200
    range_items = range_res.json()["items"]
    assert len(range_items) > 0
    for s in range_items:
        assert s["start_utc"] >= base_time + 120
        assert s["start_utc"] < base_time + 600

    # 5. Test Filtering by app_name
    app_res = await client.get("/api/v1/activity/sessions", params={"app_name": "Code.exe", "limit": 50})
    assert app_res.status_code == 200
    app_items = app_res.json()["items"]
    assert len(app_items) > 0
    assert all(s["app_name"] == "Code.exe" for s in app_items)
