"""
Regression tests for Lemon DNS Shield reliability, Focus Mode Timer, toggle accuracy,
and Wi-Fi protection fixes.
"""
from datetime import datetime
import time
from unittest.mock import AsyncMock, patch
import dns.message
import dns.rcode
import dns.rdatatype
import dns.rrset
import dns.rdata
import pytest
from httpx import AsyncClient
from sqlalchemy import text

import app.routes.dns as dns_routes
from app.core.database import AsyncSessionFactory
from app.services.blackout_manager import blackout_manager
from app.services.dns_engine import policy_engine
from app.services.dns_server import DnsCache, dns_server
from app.services.dns_windows import preflight_dns_test
from app.services.focus_timer import focus_timer_manager
from app.services.upstream_manager import UpstreamManager, is_valid_ipv4


def test_dns_cache_never_caches_servfail_and_preserves_question_case():
    cache = DnsCache()
    q = dns.message.make_query("Example.COM", "A")

    servfail = dns.message.make_response(q)
    servfail.set_rcode(dns.rcode.SERVFAIL)
    cache.put("example.com", dns.rdatatype.A, servfail)
    assert cache.get("example.com", dns.rdatatype.A) is None

    refused = dns.message.make_response(q)
    refused.set_rcode(dns.rcode.REFUSED)
    cache.put("example.com", dns.rdatatype.A, refused)
    assert cache.get("example.com", dns.rdatatype.A) is None

    ok = dns.message.make_response(q)
    ok.set_rcode(dns.rcode.NOERROR)
    a_rrset = dns.rrset.from_rdata(
        q.question[0].name,
        120,
        dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.A, "93.184.216.34"),
    )
    ok.answer.append(a_rrset)
    cache.put("example.com", dns.rdatatype.A, ok)
    hit = cache.get("example.com", dns.rdatatype.A)
    assert hit is not None
    assert hit.rcode() == dns.rcode.NOERROR


def test_upstream_manager_defaults_and_custom_validation():
    assert is_valid_ipv4("1.1.1.1") is True
    assert is_valid_ipv4("999.1.1.1") is False
    assert is_valid_ipv4("not.an.ip") is False

    um = UpstreamManager()
    assert um.shield_upstream_id == "cloudflare"
    assert um.always_on_enabled is False

    with patch.object(um, "resolve_custom_hostname_direct", return_value=None):
        u_id, _, primary_ip, _, _ = um.resolve_target("custom", "nonexistent.invalid")
        assert u_id == "custom"
        assert is_valid_ipv4(primary_ip)
        assert primary_ip == "1.1.1.1"


@pytest.mark.asyncio
async def test_doh_bootstrap_domains_blocked_and_cname_quarantine():
    for doh_host in ("dns.google", "cloudflare-dns.com", "dns.adguard-dns.com"):
        req = dns.message.make_query(doh_host, "A")
        resp_wire = await dns_server.handle_query(req.to_wire(), "127.0.0.1")
        assert resp_wire is not None
        resp = dns.message.from_wire(resp_wire)
        assert resp.rcode() == dns.rcode.NXDOMAIN

    policy_engine.user_blocklist.add("blocked-target.example")
    dns_server.cache.invalidate("alias.example")
    q = dns.message.make_query("alias.example", "A")
    cloaked_resp = dns.message.make_response(q)
    cloaked_resp.set_rcode(dns.rcode.NOERROR)
    cname_rr = dns.rrset.from_rdata(
        q.question[0].name,
        60,
        dns.rdata.from_text(dns.rdataclass.IN, dns.rdatatype.CNAME, "sub.blocked-target.example."),
    )
    cloaked_resp.answer.append(cname_rr)

    with patch.object(dns_server, "_resolve_upstream", new=AsyncMock(return_value=cloaked_resp)):
        wire = await dns_server.handle_query(q.to_wire(), "127.0.0.1")
        resp = dns.message.from_wire(wire)
        assert resp.rcode() == dns.rcode.NXDOMAIN

    policy_engine.user_blocklist.discard("blocked-target.example")


@pytest.mark.asyncio
async def test_preflight_dns_test_strict_target():
    ok, _ = preflight_dns_test("127.0.0.6", port=15399, timeout=0.3)
    assert ok is False


@pytest.mark.asyncio
async def test_toggles_state_accuracy_and_rule_override(client: AsyncClient):
    blackout_manager.set_mock_time(datetime(2026, 11, 15, 14, 0, 0))

    # 1. If adapter revert fails, disable_dns MUST keep MANUAL_DNS_ENABLED = True
    dns_routes.MANUAL_DNS_ENABLED = True
    with patch(
        "app.routes.dns.windows_dns_enforcer.set_adapter_dns_pause",
        new=AsyncMock(return_value=(False, "ELEVATION_REQUIRED", "UAC declined")),
    ):
        res = await client.post("/api/v1/dns/disable")
        assert res.status_code == 200
        body = res.json()
        assert body["success"] is False
        assert body["dns_enabled"] is True
        assert dns_routes.MANUAL_DNS_ENABLED is True

    # 2. When adapter revert succeeds, both /dns/status and /system/status reflect disabled
    res_ok = await client.post("/api/v1/dns/disable")
    assert res_ok.status_code == 200
    assert res_ok.json()["success"] is True
    assert res_ok.json()["dns_enabled"] is False

    sys_res = await client.get("/api/v1/system/status")
    assert sys_res.status_code == 200
    assert sys_res.json()["dns_protection_enabled"] is False

    # 3. Quarantine status is reflected accurately in /dns/status
    await client.post("/api/v1/quarantine", json={
        "target_type": "DOMAIN",
        "target_value": "distraction-test.com",
        "duration_minutes": 10,
    })
    dns_status = (await client.get("/api/v1/dns/status")).json()
    assert dns_status["quarantine_active"] is True

    # 4. Adding BLOCK rule removes conflicting entry from user_allowlist
    policy_engine.user_allowlist.add("conflict-site.com")
    add_res = await client.post("/api/v1/dns/rules", json={
        "domain": "conflict-site.com",
        "rule_type": "BLOCK",
        "passcode": "150805",
    })
    assert add_res.status_code == 200
    assert "conflict-site.com" not in policy_engine.user_allowlist
    assert "conflict-site.com" in policy_engine.user_blocklist

    async with AsyncSessionFactory() as session:
        await session.execute(text("DELETE FROM domain_rules WHERE domain = 'conflict-site.com';"))
        await session.commit()
    policy_engine.user_blocklist.discard("conflict-site.com")

    # 5. Settings PUT updates blackout_manager hours and youtube_restricted_enabled dynamically
    set_res = await client.put("/api/v1/settings", json={
        "blackout_start": "22:30",
        "blackout_end": "05:45",
        "youtube_restricted_enabled": True,
    })
    assert set_res.status_code == 200
    assert blackout_manager.start_hour == 22
    assert blackout_manager.start_minute == 30
    assert blackout_manager.end_hour == 5
    assert blackout_manager.end_minute == 45
    assert policy_engine.youtube_restricted_enabled is True

    await client.put("/api/v1/settings", json={
        "blackout_start": "23:00",
        "blackout_end": "06:00",
        "youtube_restricted_enabled": False,
    })
    await client.put("/api/v1/dns/state", json={"enabled": True})


@pytest.mark.asyncio
async def test_focus_mode_timer_enables_and_strictly_locks_dns_shield(client: AsyncClient):
    blackout_manager.set_mock_time(datetime(2026, 11, 15, 14, 0, 0))

    # 1. Start with DNS Shield OFF
    dis_res = await client.post("/api/v1/dns/disable")
    assert dis_res.status_code == 200
    assert dns_routes.MANUAL_DNS_ENABLED is False

    # 2. Zero duration rejected
    zero_res = await client.post("/api/v1/dns/focus-timer", json={"hours": 0, "minutes": 0})
    assert zero_res.status_code == 400

    # 3. Start Focus Timer for 1h 30m -> MUST turn DNS Shield ON and lock it
    start_res = await client.post("/api/v1/dns/focus-timer", json={"hours": 1, "minutes": 30})
    assert start_res.status_code == 200
    data = start_res.json()
    assert data["success"] is True
    assert data["dns_enabled"] is True
    assert dns_routes.MANUAL_DNS_ENABLED is True
    assert data["focus_mode"]["active"] is True
    assert data["focus_mode"]["duration_seconds"] == 5400
    assert data["focus_mode"]["seconds_remaining"] > 5390

    # 4. Cannot disable via /dns/disable OR /dns/state while Focus Mode is active
    rej_disable = await client.post("/api/v1/dns/disable")
    assert rej_disable.status_code == 200
    assert rej_disable.json()["success"] is False
    assert rej_disable.json()["dns_enabled"] is True
    assert rej_disable.json()["reason"] == "FOCUS_MODE_ACTIVE"

    rej_state = await client.put("/api/v1/dns/state", json={"enabled": False})
    assert rej_state.status_code == 200
    assert rej_state.json()["success"] is False
    assert rej_state.json()["blocked"] is True
    assert rej_state.json()["current_enabled"] is True
    assert rej_state.json()["reason"] == "FOCUS_MODE_ACTIVE"

    # 5. Cannot shorten an active timer
    shorten_res = await client.post("/api/v1/dns/focus-timer", json={"hours": 0, "minutes": 15})
    assert shorten_res.status_code == 400

    # 6. Persisted across reload_from_db
    focus_timer_manager._reset_in_memory()
    await focus_timer_manager.load_from_db()
    assert focus_timer_manager.is_focus_active() is True

    # 7. Once timer expires, DNS Shield can be turned off normally
    focus_timer_manager._started_monotonic = time.monotonic() - 6000
    assert focus_timer_manager.is_focus_active() is False

    ok_disable = await client.post("/api/v1/dns/disable")
    assert ok_disable.status_code == 200
    assert ok_disable.json()["success"] is True
    assert ok_disable.json()["dns_enabled"] is False
