"""
Unit tests for YouTube Restricted Mode and verification that SafeSearch rewriting is removed.
"""
import pytest
import dns.message
import dns.rdatatype
import dns.rcode
from app.services.dns_server import dns_server
from app.services.dns_engine import policy_engine


@pytest.mark.asyncio
async def test_youtube_restricted_mode_toggle():
    # 1. When disabled (default)
    policy_engine.youtube_restricted_enabled = False
    req = dns.message.make_query("www.youtube.com", "A")
    resp = dns_server._handle_youtube_restricted(req, "www.youtube.com", 1)
    assert resp is None, "YouTube should not be rewritten when restricted mode is disabled"

    # 2. When enabled
    policy_engine.youtube_restricted_enabled = True
    resp_enabled = dns_server._handle_youtube_restricted(req, "www.youtube.com", 1)
    assert resp_enabled is not None
    found_ip = any(
        rdata.address == "216.239.38.119"
        for rrset in resp_enabled.answer
        if rrset.rdtype == dns.rdatatype.A
        for rdata in rrset
    )
    assert found_ip is True, "www.youtube.com should return restrictmoderate IP 216.239.38.119 when enabled"

    # 3. AAAA / HTTPS / SVCB return NODATA when YouTube Restricted is enabled
    req_aaaa = dns.message.make_query("www.youtube.com", "AAAA")
    resp_aaaa_wire = await dns_server.handle_query(req_aaaa.to_wire(), "127.0.0.1")
    resp_aaaa = dns.message.from_wire(resp_aaaa_wire)
    assert resp_aaaa.rcode() == dns.rcode.NOERROR
    assert len(resp_aaaa.answer) == 0

    policy_engine.youtube_restricted_enabled = False


def test_safesearch_rewriting_completely_removed():
    assert not hasattr(policy_engine, "safe_search_enabled")
    assert not hasattr(dns_server, "_handle_safesearch")
    req = dns.message.make_query("www.google.com", "A")
    assert dns_server._handle_youtube_restricted(req, "www.google.com", 1) is None
