"""
Tests for Idempotent DNS Desired State: PUT /api/v1/dns/state
Validates idempotency, daytime disabling, Blackout rejection, Quarantine rejection, and Strict Mode rejection.
"""
from datetime import datetime
import pytest
from httpx import AsyncClient
from app.services.blackout_manager import blackout_manager
from app.services.quarantine_manager import quarantine_manager
from app.services.strict_mode import strict_mode_manager

@pytest.mark.asyncio
async def test_dns_desired_state_lifecycle_and_idempotency(client: AsyncClient):
    # Ensure daytime
    blackout_manager.set_mock_time(datetime(2026, 11, 15, 12, 0, 0))

    # 1. State is initially enabled; requesting enabled=True is an idempotent no-op
    res1 = await client.put("/api/v1/dns/state", json={"enabled": True})
    assert res1.status_code == 200
    data1 = res1.json()
    assert data1["success"] is True
    assert data1["blocked"] is False
    assert data1["current_enabled"] is True
    assert "already in requested state" in data1["message"]

    # 2. Disable DNS during daytime with no restrictions
    res2 = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert res2.status_code == 200
    data2 = res2.json()
    assert data2["success"] is True
    assert data2["blocked"] is False
    assert data2["current_enabled"] is False

    # 3. Requesting enabled=False again is idempotent
    res3 = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert res3.status_code == 200
    data3 = res3.json()
    assert data3["success"] is True
    assert data3["blocked"] is False
    assert data3["current_enabled"] is False
    assert "already in requested state" in data3["message"]

    # 4. Re-enable DNS
    res4 = await client.put("/api/v1/dns/state", json={"enabled": True})
    assert res4.status_code == 200
    assert res4.json()["current_enabled"] is True

@pytest.mark.asyncio
async def test_dns_desired_state_rejection_conditions(client: AsyncClient):
    # Ensure DNS is currently enabled
    await client.put("/api/v1/dns/state", json={"enabled": True})

    # Condition 1: Blackout Active (23:30)
    blackout_manager.set_mock_time(datetime(2026, 11, 15, 23, 30, 0))
    res_bo = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert res_bo.status_code == 200
    data_bo = res_bo.json()
    assert data_bo["success"] is False
    assert data_bo["blocked"] is True
    assert data_bo["reason"] == "BLACKOUT_ACTIVE"
    assert data_bo["current_enabled"] is True
    assert data_bo["blackout"]["active"] is True

    # Reset time to daytime
    blackout_manager.set_mock_time(datetime(2026, 11, 15, 14, 0, 0))

    # Condition 2: Quarantine Active
    await client.post("/api/v1/quarantine", json={
        "target_type": "DOMAIN",
        "target_value": "focusblock.com",
        "duration_minutes": 15
    })
    res_quar = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert res_quar.status_code == 200
    data_quar = res_quar.json()
    assert data_quar["success"] is False
    assert data_quar["blocked"] is True
    assert data_quar["reason"] == "QUARANTINE_ACTIVE"
    assert data_quar["current_enabled"] is True

    # Clear quarantine
    quarantine_manager._active_domain_quarantines.clear()
    quarantine_manager._active_app_quarantines.clear()

    # Condition 3: Strict Mode Active
    await client.post("/api/v1/quarantine/strict-mode/enable", json={"passcode": "SecretPass123!"})
    res_sm = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert res_sm.status_code == 200
    data_sm = res_sm.json()
    assert data_sm["success"] is False
    assert data_sm["blocked"] is True
    assert data_sm["reason"] == "STRICT_MODE_LOCKED"
    assert data_sm["current_enabled"] is True
