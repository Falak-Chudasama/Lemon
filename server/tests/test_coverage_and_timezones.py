"""
Tests for IANA Timezone Boundaries & Activity Coverage Analysis.
Validates exact midnight boundaries, gap detection, and collector telemetry breakdown.
"""
from zoneinfo import ZoneInfo
from datetime import datetime
import pytest
from httpx import AsyncClient
from app.core.database import AsyncSessionFactory
from app.models.db_models import ActivitySessionModel, RawEventModel

@pytest.mark.asyncio
async def test_iana_timezone_boundaries(client: AsyncClient):
    # 1. Query for Asia/Kolkata timezone (+05:30)
    target_date = "2026-11-15"
    res_kolkata = await client.get(f"/api/v1/activity/date/{target_date}", params={"timezone": "Asia/Kolkata"})
    assert res_kolkata.status_code == 200
    data_kolkata = res_kolkata.json()
    cov_kolkata = data_kolkata["coverage"]
    assert cov_kolkata is not None
    assert cov_kolkata["timezone"] == "Asia/Kolkata"

    # Verify expected ISO strings and UTC boundaries
    # 2026-11-15 00:00:00+05:30 -> UTC timestamp
    dt_kolkata_start = datetime(2026, 11, 15, 0, 0, 0, tzinfo=ZoneInfo("Asia/Kolkata"))
    dt_kolkata_end = datetime(2026, 11, 16, 0, 0, 0, tzinfo=ZoneInfo("Asia/Kolkata"))

    assert cov_kolkata["period_start_utc"] == dt_kolkata_start.timestamp()
    assert cov_kolkata["period_end_utc"] == dt_kolkata_end.timestamp()
    assert cov_kolkata["period_start_iso"] == dt_kolkata_start.isoformat()
    assert cov_kolkata["period_end_iso"] == dt_kolkata_end.isoformat()
    assert cov_kolkata["expected_span_seconds"] == 86400.0

    # 2. Query for UTC timezone
    res_utc = await client.get(f"/api/v1/activity/date/{target_date}", params={"timezone": "UTC"})
    assert res_utc.status_code == 200
    cov_utc = res_utc.json()["coverage"]
    assert cov_utc["timezone"] == "UTC"
    dt_utc_start = datetime(2026, 11, 15, 0, 0, 0, tzinfo=ZoneInfo("UTC"))
    assert cov_utc["period_start_utc"] == dt_utc_start.timestamp()

    # 3. Query with invalid timezone should return 400 Bad Request
    res_bad = await client.get(f"/api/v1/activity/date/{target_date}", params={"timezone": "Mars/Olympus_Mons"})
    assert res_bad.status_code == 400
    assert "Invalid IANA timezone" in res_bad.json()["detail"]

@pytest.mark.asyncio
async def test_coverage_gap_detection(client: AsyncClient):
    # Set up sessions on 2026-06-20 UTC with an intentional 1000s gap
    tz_utc = ZoneInfo("UTC")
    day_start = datetime(2026, 6, 20, 0, 0, 0, tzinfo=tz_utc).timestamp()

    s1_start = day_start + 3600  # 01:00 UTC
    s1_end = s1_start + 1800     # 01:30 UTC (duration 1800s)

    # 1000 second gap here (01:30 to 01:46:40)
    gap_duration = 1000.0
    s2_start = s1_end + gap_duration
    s2_end = s2_start + 1200     # duration 1200s

    async with AsyncSessionFactory() as session:
        session.add(ActivitySessionModel(
            app_name="Code.exe",
            window_title="Lemon Project",
            start_utc=s1_start,
            end_utc=s1_end,
            duration_seconds=1800.0,
            collector="native-windows-collector",
            category="Development",
            is_closed=True,
            termination_reason="NORMAL_TRANSITION"
        ))
        session.add(ActivitySessionModel(
            app_name="chrome.exe",
            window_title="Documentation",
            start_utc=s2_start,
            end_utc=s2_end,
            duration_seconds=1200.0,
            collector="chromium-extension",
            category="Browsing",
            is_closed=True,
            termination_reason="NORMAL_TRANSITION"
        ))
        await session.commit()

    res = await client.get("/api/v1/activity/date/2026-06-20", params={"timezone": "UTC"})
    assert res.status_code == 200
    data = res.json()
    coverage = data["coverage"]
    assert coverage is not None

    # Check observed spans and coverage ratio
    assert coverage["total_observed_seconds"] >= 3000.0
    assert 0.0 < coverage["coverage_ratio"] < 1.0

    # Check gap detection
    gaps = coverage["gaps"]
    assert len(gaps) >= 1
    # Find our specific 1000s gap
    matching_gap = next((g for g in gaps if abs(g["gap_duration_seconds"] - 1000.0) < 1.0), None)
    assert matching_gap is not None
    assert matching_gap["gap_type"] == "TELEMETRY_GAP"
    assert matching_gap["gap_start_utc"] == s1_end
    assert matching_gap["gap_end_utc"] == s2_start

    # Check collector breakdown
    collectors = coverage["active_collectors"]
    assert "native-windows-collector" in collectors
    assert "chromium-extension" in collectors
