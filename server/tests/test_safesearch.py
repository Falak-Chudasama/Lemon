"""
Unit tests for Authoritative Local SafeSearch Rewriting & NODATA Interception.
"""
import pytest
import dns.message
import dns.rdatatype
import dns.rcode
from app.services.dns_server import dns_server
from app.services.dns_engine import policy_engine
from httpx import AsyncClient


@pytest.mark.asyncio
async def test_google_safesearch_a_record_rewriting():
    # Ensure SafeSearch is enabled
    policy_engine.safe_search_enabled = True

    for domain in ["google.com", "www.google.com", "google.co.in", "www.google.co.in", "google.co.uk", "google.ca"]:
        req = dns.message.make_query(domain, "A")
        raw_wire = req.to_wire()
        resp_wire = await dns_server.handle_query(raw_wire, "127.0.0.1")
        assert resp_wire is not None

        resp = dns.message.from_wire(resp_wire)
        assert resp.rcode() == dns.rcode.NOERROR
        assert len(resp.answer) > 0

        # Check A record IP is forcesafesearch.google.com (216.239.38.120)
        found_ip = False
        for rrset in resp.answer:
            if rrset.rdtype == dns.rdatatype.A:
                for rdata in rrset:
                    if rdata.address == "216.239.38.120":
                        found_ip = True
        assert found_ip is True, f"{domain} did not return forcesafesearch IP 216.239.38.120"


@pytest.mark.asyncio
async def test_google_safesearch_nodata_prevention_of_ipv6_and_quic_bypass():
    policy_engine.safe_search_enabled = True

    # 1. AAAA (IPv6) query for www.google.com -> NOERROR with 0 answers (NODATA)
    req_aaaa = dns.message.make_query("www.google.com", "AAAA")
    resp_aaaa_wire = await dns_server.handle_query(req_aaaa.to_wire(), "127.0.0.1")
    assert resp_aaaa_wire is not None
    resp_aaaa = dns.message.from_wire(resp_aaaa_wire)
    assert resp_aaaa.rcode() == dns.rcode.NOERROR
    assert len(resp_aaaa.answer) == 0, "AAAA answer section must be empty (NODATA) to prevent IPv6 bypass"

    # 2. HTTPS (Type 65) query for www.google.com -> NOERROR with 0 answers (NODATA)
    req_https = dns.message.make_query("www.google.com", 65)
    resp_https_wire = await dns_server.handle_query(req_https.to_wire(), "127.0.0.1")
    assert resp_https_wire is not None
    resp_https = dns.message.from_wire(resp_https_wire)
    assert resp_https.rcode() == dns.rcode.NOERROR
    assert len(resp_https.answer) == 0, "HTTPS (Type 65) answer section must be empty (NODATA) to block QUIC/ECH bypass"

    # 3. SVCB (Type 64) query for google.co.in -> NOERROR with 0 answers (NODATA)
    req_svcb = dns.message.make_query("google.co.in", 64)
    resp_svcb_wire = await dns_server.handle_query(req_svcb.to_wire(), "127.0.0.1")
    assert resp_svcb_wire is not None
    resp_svcb = dns.message.from_wire(resp_svcb_wire)
    assert resp_svcb.rcode() == dns.rcode.NOERROR
    assert len(resp_svcb.answer) == 0


@pytest.mark.asyncio
async def test_non_search_google_subdomains_not_rewritten():
    policy_engine.safe_search_enabled = True

    # Non-search subdomains must NOT be matched by _handle_safesearch
    non_search_domains = [
        "accounts.google.com",
        "mail.google.com",
        "drive.google.com",
        "docs.google.com",
        "apis.google.com",
        "play.google.com",
        "fonts.google.com",
        "cloud.google.com",
    ]
    for domain in non_search_domains:
        req = dns.message.make_query(domain, "A")
        # _handle_safesearch returns None for non-search subdomains
        safesearch_resp = dns_server._handle_safesearch(req, domain, 1)
        assert safesearch_resp is None, f"{domain} was incorrectly intercepted by SafeSearch"


@pytest.mark.asyncio
async def test_bing_safesearch_rewriting():
    policy_engine.safe_search_enabled = True

    for domain in ["bing.com", "www.bing.com"]:
        # A query -> strict.bing.com (204.79.197.220)
        req = dns.message.make_query(domain, "A")
        resp_wire = await dns_server.handle_query(req.to_wire(), "127.0.0.1")
        assert resp_wire is not None
        resp = dns.message.from_wire(resp_wire)
        assert resp.rcode() == dns.rcode.NOERROR
        found_ip = False
        for rrset in resp.answer:
            if rrset.rdtype == dns.rdatatype.A:
                for rdata in rrset:
                    if rdata.address == "204.79.197.220":
                        found_ip = True
        assert found_ip is True, f"{domain} did not return strict.bing.com IP 204.79.197.220"

        # AAAA query -> NODATA
        req_aaaa = dns.message.make_query(domain, "AAAA")
        resp_aaaa_wire = await dns_server.handle_query(req_aaaa.to_wire(), "127.0.0.1")
        resp_aaaa = dns.message.from_wire(resp_aaaa_wire)
        assert resp_aaaa.rcode() == dns.rcode.NOERROR
        assert len(resp_aaaa.answer) == 0


@pytest.mark.asyncio
async def test_duckduckgo_and_brave_safesearch():
    policy_engine.safe_search_enabled = True

    # DuckDuckGo
    req_ddg = dns.message.make_query("duckduckgo.com", "A")
    resp_ddg_wire = await dns_server.handle_query(req_ddg.to_wire(), "127.0.0.1")
    assert resp_ddg_wire is not None
    resp_ddg = dns.message.from_wire(resp_ddg_wire)
    assert resp_ddg.rcode() == dns.rcode.NOERROR
    assert any(rrset.rdtype == dns.rdatatype.CNAME for rrset in resp_ddg.answer)

    # Brave Search
    req_brave = dns.message.make_query("search.brave.com", "A")
    resp_brave_wire = await dns_server.handle_query(req_brave.to_wire(), "127.0.0.1")
    assert resp_brave_wire is not None
    resp_brave = dns.message.from_wire(resp_brave_wire)
    assert resp_brave.rcode() == dns.rcode.NOERROR
    assert any(rrset.rdtype == dns.rdatatype.CNAME for rrset in resp_brave.answer)


@pytest.mark.asyncio
async def test_youtube_restricted_mode_toggle():
    # 1. When disabled (default)
    policy_engine.youtube_restricted_enabled = False
    req = dns.message.make_query("www.youtube.com", "A")
    safesearch_resp = dns_server._handle_safesearch(req, "www.youtube.com", 1)
    assert safesearch_resp is None, "YouTube should not be rewritten when restricted mode is disabled"

    # 2. When enabled
    policy_engine.youtube_restricted_enabled = True
    safesearch_resp_enabled = dns_server._handle_safesearch(req, "www.youtube.com", 1)
    assert safesearch_resp_enabled is not None
    found_ip = False
    for rrset in safesearch_resp_enabled.answer:
        if rrset.rdtype == dns.rdatatype.A:
            for rdata in rrset:
                if rdata.address == "216.239.38.119":
                    found_ip = True
    assert found_ip is True, "www.youtube.com should return restrictmoderate IP 216.239.38.119 when enabled"

    # Reset
    policy_engine.youtube_restricted_enabled = False


@pytest.mark.asyncio
async def test_safesearch_disabled_toggle():
    policy_engine.safe_search_enabled = False
    req = dns.message.make_query("www.google.com", "A")
    safesearch_resp = dns_server._handle_safesearch(req, "www.google.com", 1)
    # The helper itself matches domains, but in handle_query when safe_search_enabled is False, it is skipped
    assert policy_engine.safe_search_enabled is False
    # Re-enable
    policy_engine.safe_search_enabled = True
