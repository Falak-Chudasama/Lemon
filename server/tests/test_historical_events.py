"""
Tests for Historical Activity Events Endpoint: GET /api/v1/activity/events
Validates keyset cursor pagination, range boundaries, ordering, and filtering.
"""
import pytest
from httpx import AsyncClient

@pytest.mark.asyncio
async def test_historical_events_keyset_pagination_and_filtering(client: AsyncClient):
    base_time = 1700000000.0  # arbitrary baseline UTC timestamp

    # 1. Ingest 15 distinct events across two collectors and two event types
    events_payload = []
    for i in range(15):
        collector = "native-windows-collector" if i % 2 == 0 else "chromium-extension"
        event_type = "WINDOW_FOCUS" if i < 10 else "HEARTBEAT"
        events_payload.append({
            "timestamp_utc": base_time + (i * 10),
            "event_type": event_type,
            "collector": collector,
            "app_name": "Code.exe" if i % 2 == 0 else "chrome.exe",
            "window_title": f"Editor Window #{i}",
            "domain": "github.com" if i % 2 != 0 else None,
            "url": "https://github.com/project" if i % 2 != 0 else None,
            "virtual_desktop": "Desktop 1"
        })

    ingest_res = await client.post("/api/v1/activity/ingest", json=events_payload)
    assert ingest_res.status_code == 200
    assert ingest_res.json()["processed_count"] == 15

    # 2. Page through all events with limit=5 using cursor
    cursor = None
    retrieved_events = []
    page_count = 0

    while True:
        params = {"limit": 5}
        if cursor:
            params["cursor"] = cursor

        res = await client.get("/api/v1/activity/events", params=params)
        assert res.status_code == 200
        page = res.json()
        items = page["items"]
        retrieved_events.extend(items)
        page_count += 1

        if not page["has_more"]:
            assert page["next_cursor"] is None
            break
        cursor = page["next_cursor"]
        assert cursor is not None

    assert page_count >= 3
    # Check total retrieved count
    event_ids = [e["id"] for e in retrieved_events]
    # Keyset pagination must return unique events with zero duplicates
    assert len(event_ids) == len(set(event_ids))
    # Order must be strictly non-decreasing timestamp_utc
    timestamps = [e["timestamp_utc"] for e in retrieved_events]
    assert timestamps == sorted(timestamps)

    # 3. Test timestamp range filtering (start_utc and end_utc)
    # Range covering events 3 to 7: [base_time + 30, base_time + 80)
    range_res = await client.get("/api/v1/activity/events", params={
        "start_utc": base_time + 30,
        "end_utc": base_time + 80,
        "limit": 50
    })
    assert range_res.status_code == 200
    range_data = range_res.json()
    range_items = range_data["items"]
    # Events at index 3, 4, 5, 6, 7 (5 events)
    assert len(range_items) == 5
    for item in range_items:
        assert base_time + 30 <= item["timestamp_utc"] < base_time + 80

    # 4. Test filtering by collector
    coll_res = await client.get("/api/v1/activity/events", params={
        "collector": "chromium-extension",
        "start_utc": base_time,
        "end_utc": base_time + 150,
        "limit": 50
    })
    assert coll_res.status_code == 200
    coll_items = coll_res.json()["items"]
    assert len(coll_items) > 0
    assert all(item["collector"] == "chromium-extension" for item in coll_items)

    # 5. Test filtering by event_type
    type_res = await client.get("/api/v1/activity/events", params={
        "event_type": "HEARTBEAT",
        "start_utc": base_time,
        "end_utc": base_time + 150,
        "limit": 50
    })
    assert type_res.status_code == 200
    type_items = type_res.json()["items"]
    assert len(type_items) == 5
    assert all(item["event_type"] == "HEARTBEAT" for item in type_items)

    # 6. Test invalid range validation
    bad_res = await client.get("/api/v1/activity/events", params={
        "start_utc": base_time + 100,
        "end_utc": base_time + 50
    })
    assert bad_res.status_code == 400
    assert "must be strictly less than end_utc" in bad_res.json()["detail"]
