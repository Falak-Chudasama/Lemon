"""
Tests for Quarantine Cancellation & Strict Mode Enforcement.
Validates DELETE /api/v1/quarantine/{quarantine_id}, idempotency, and Strict Mode locks.
"""
import pytest
from httpx import AsyncClient
from app.services.quarantine_manager import quarantine_manager
from app.services.strict_mode import strict_mode_manager

@pytest.mark.asyncio
async def test_quarantine_cancellation_lifecycle(client: AsyncClient):
    # 1. Create a 30-minute domain quarantine
    create_res = await client.post("/api/v1/quarantine", json={
        "target_type": "DOMAIN",
        "target_value": "reddit.com",
        "duration_minutes": 30,
        "reason": "Deep Work Sprint"
    })
    assert create_res.status_code == 200
    q_data = create_res.json()
    q_id = q_data["id"]
    assert q_data["is_active"] is True
    assert quarantine_manager.is_domain_quarantined("reddit.com") is True

    # 2. Cancel the quarantine while Strict Mode is NOT locked
    del_res = await client.delete(f"/api/v1/quarantine/{q_id}")
    assert del_res.status_code == 200
    cancelled_data = del_res.json()
    assert cancelled_data["id"] == q_id
    assert cancelled_data["is_active"] is False
    assert cancelled_data["remaining_seconds"] == 0.0

    # Policy cache must reflect that the domain is no longer quarantined
    assert quarantine_manager.is_domain_quarantined("reddit.com") is False

    # 3. Idempotent deletion: cancelling an already-cancelled quarantine succeeds
    del_res2 = await client.delete(f"/api/v1/quarantine/{q_id}")
    assert del_res2.status_code == 200
    assert del_res2.json()["is_active"] is False

    # 4. Deleting a non-existent quarantine returns 404
    del_res_404 = await client.delete("/api/v1/quarantine/9999999")
    assert del_res_404.status_code == 404

@pytest.mark.asyncio
async def test_quarantine_cancellation_blocked_by_strict_mode(client: AsyncClient):
    # 1. Create a quarantine
    create_res = await client.post("/api/v1/quarantine", json={
        "target_type": "DOMAIN",
        "target_value": "distraction.com",
        "duration_minutes": 60,
        "reason": "Focus Session"
    })
    assert create_res.status_code == 200
    q_id = create_res.json()["id"]

    # 2. Enable Strict Mode
    enable_sm_res = await client.post("/api/v1/quarantine/strict-mode/enable", json={"passcode": "SecretPass123!"})
    assert enable_sm_res.status_code == 200
    assert await strict_mode_manager.is_strictly_locked() is True

    # 3. Attempt to cancel quarantine -> MUST fail with 403 Forbidden
    del_res = await client.delete(f"/api/v1/quarantine/{q_id}")
    assert del_res.status_code == 403
    assert "Strict Mode Active" in del_res.json()["detail"]

    # Verify quarantine is STILL active
    assert quarantine_manager.is_domain_quarantined("distraction.com") is True
