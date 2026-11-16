"""
Tests for Data Retention & Earliest Record Introspection.
Validates GET /api/v1/system/retention and tiered policy configurations.
"""
from datetime import datetime, timezone
import pytest
from httpx import AsyncClient

@pytest.mark.asyncio
async def test_retention_policy_and_bounds(client: AsyncClient):
    # 1. Ingest an event with a specific known timestamp
    sample_ts = 1680000000.0  # historical timestamp
    await client.post("/api/v1/activity/ingest", json=[{
        "timestamp_utc": sample_ts,
        "event_type": "WINDOW_FOCUS",
        "collector": "native-windows-collector",
        "app_name": "historical_app.exe"
    }])

    # 2. Query retention status
    res = await client.get("/api/v1/system/retention")
    assert res.status_code == 200
    data = res.json()

    # Check retention policies
    policies = data["policies"]
    assert policies["raw_events_days"] == 30
    assert policies["sessions_days"] == 90
    assert policies["daily_aggregates_days"] == 365
    assert policies["dns_queries_days"] == 7
    assert policies["quarantine_history_days"] == 180
    assert policies["audit_log_days"] == 365

    # Check earliest raw event
    assert data["earliest_raw_event_utc"] is not None
    assert data["earliest_raw_event_utc"] <= sample_ts
    assert data["earliest_raw_event_iso"] is not None
    # Validate ISO formatting
    dt = datetime.fromisoformat(data["earliest_raw_event_iso"])
    assert dt.tzinfo is not None

    # Check current time
    assert data["current_time_utc"] > 0
    assert data["current_time_iso"] is not None
