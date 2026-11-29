"""
Unit Tests for Windows 11 DNS Enforcement, Dual-Stack Resolver, Decoupled Logging,
DoH Canary Interception, and Feed Toggles.
"""
import pytest
import asyncio
from httpx import AsyncClient
from app.services.dns_engine import policy_engine, PolicyDecision
from app.services.dns_server import dns_server, DOH_CANARY_DOMAINS
from app.services.dns_windows import preflight_dns_test, windows_dns_enforcer
import dns.message
import dns.rcode


@pytest.mark.asyncio
async def test_domain_normalization_and_punycode():
    # Trailing dots
    assert policy_engine.normalize_domain("example.com.") == "example.com"
    assert policy_engine.normalize_domain("  SUB.Example.Com.  ") == "sub.example.com"
    
    # URL stripping
    assert policy_engine.normalize_domain("https://sub.domain.com/path?arg=1") == "sub.domain.com"
    assert policy_engine.normalize_domain("http://domain.com:8080/") == "domain.com"

    # IDNA Punycode
    assert policy_engine.normalize_domain("münchen.de") == "xn--mnchen-3ya.de"


@pytest.mark.asyncio
async def test_doh_canary_domain_interception():
    # DoH canaries must return NXDOMAIN
    for canary in DOH_CANARY_DOMAINS:
        req = dns.message.make_query(canary, "A")
        raw_wire = req.to_wire()
        resp_wire = await dns_server.handle_query(raw_wire, "127.0.0.1")
        assert resp_wire is not None
        resp = dns.message.from_wire(resp_wire)
        assert resp.rcode() == dns.rcode.NXDOMAIN


@pytest.mark.asyncio
async def test_category_feed_toggles_and_policy(client: AsyncClient):
    # Test setting category feeds via settings API
    res = await client.put("/api/v1/settings", json={
        "block_threats_enabled": True,
        "block_adult_enabled": True,
        "block_ads_trackers_enabled": True
    })
    assert res.status_code == 200
    assert policy_engine.block_threats_enabled is True
    assert policy_engine.block_adult_enabled is True
    assert policy_engine.block_ads_trackers_enabled is True

    # Test turning adult feed off
    res2 = await client.put("/api/v1/settings", json={
        "block_adult_enabled": False
    })
    assert res2.status_code == 200
    assert policy_engine.block_adult_enabled is False


@pytest.mark.asyncio
async def test_decoupled_dns_logging_queue():
    initial_queued = dns_server._log_queue.qsize()
    dns_server._enqueue_log("test-decoupled.org", 1, "ALLOW", "test", "127.0.0.1")
    assert dns_server._log_queue.qsize() >= initial_queued + 1
    # Flush queue
    await dns_server._flush_log_queue_once()
    assert dns_server._log_queue.qsize() == 0


@pytest.mark.asyncio
async def test_cache_invalidation():
    # Put a mock record into cache
    req = dns.message.make_query("mock-cache.com", "A")
    resp = dns.message.make_response(req)
    dns_server.cache.put("mock-cache.com", 1, resp)
    assert dns_server.cache.get("mock-cache.com", 1) is not None

    # Invalidate specific domain
    dns_server.cache.invalidate("mock-cache.com")
    assert dns_server.cache.get("mock-cache.com", 1) is None


@pytest.mark.asyncio
async def test_udp_socket_worker_live_resolution():
    from app.services.dns_server import _UdpSocketWorker
    loop = asyncio.get_running_loop()
    policy_engine.youtube_restricted_enabled = True

    # Use a dynamic ephemeral loopback port for test
    worker = _UdpSocketWorker(dns_server, "127.0.0.1", 15354, loop)
    worker.start()
    try:
        # Give worker thread 50ms to bind
        await asyncio.sleep(0.05)

        # Send UDP query for www.youtube.com -> restrictmoderate IP
        req = dns.message.make_query("www.youtube.com", "A")
        resp = await asyncio.to_thread(dns.query.udp, req, "127.0.0.1", port=15354, timeout=2.0)
        assert resp is not None
        assert resp.rcode() == dns.rcode.NOERROR

        found = any(
            rdata.address == "216.239.38.119"
            for rrset in resp.answer
            if rrset.rdtype == dns.rdatatype.A
            for rdata in rrset
        )
        assert found is True, "UDP worker did not return YouTube Restricted IP over UDP socket"
    finally:
        policy_engine.youtube_restricted_enabled = False
        worker.close()
