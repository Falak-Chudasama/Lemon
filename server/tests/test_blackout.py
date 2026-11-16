"""
Unit tests for Lemon Blackout Mandatory DNS Protection.
Tests boundary conditions, midnight crossing, and disable request rejection.
"""
from datetime import datetime, timezone
import pytest
from app.services.blackout_manager import BlackoutManager

def test_blackout_boundary_conditions():
    bm = BlackoutManager(start_hour=23, start_minute=0, end_hour=6, end_minute=0)

    # 1. Daytime: 14:30 -> Inactive
    bm.set_mock_time(datetime(2026, 11, 15, 14, 30, 0))
    assert not bm.is_blackout_active()
    allowed, rejection = bm.validate_dns_disable_request()
    assert allowed is True
    assert rejection is None

    # 2. Right before Blackout: 22:59:59 -> Inactive
    bm.set_mock_time(datetime(2026, 11, 15, 22, 59, 59))
    assert not bm.is_blackout_active()

    # 3. Exactly at start: 23:00:00 -> Active!
    bm.set_mock_time(datetime(2026, 11, 15, 23, 0, 0))
    assert bm.is_blackout_active()
    allowed, rejection = bm.validate_dns_disable_request()
    assert allowed is False
    assert rejection["success"] is False
    assert rejection["dns_enabled"] is True
    assert rejection["reason"] == "BLACKOUT_ACTIVE"
    assert "cannot be disabled" in rejection["message"]
    assert rejection["blackout"]["active"] is True
    assert rejection["blackout"]["start"] == "23:00"
    assert rejection["blackout"]["end"] == "06:00"

    # 4. Midnight: 00:00:00 -> Active!
    bm.set_mock_time(datetime(2026, 11, 16, 0, 0, 0))
    assert bm.is_blackout_active()

    # 5. Middle of the night: 03:15:00 -> Active!
    bm.set_mock_time(datetime(2026, 11, 16, 3, 15, 0))
    assert bm.is_blackout_active()

    # 6. Right before end: 05:59:59 -> Active!
    bm.set_mock_time(datetime(2026, 11, 16, 5, 59, 59))
    assert bm.is_blackout_active()

    # 7. Exactly at end: 06:00:00 -> Inactive!
    bm.set_mock_time(datetime(2026, 11, 16, 6, 0, 0))
    assert not bm.is_blackout_active()
    allowed, rejection = bm.validate_dns_disable_request()
    assert allowed is True
    assert rejection is None
