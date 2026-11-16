"""
Unit tests for Lemon Domain Policy Engine.
Verifies precedence rules, subdomain walk, and feed enforcement.
"""
import pytest
from app.services.dns_engine import DomainPolicyEngine, PolicyDecision

def test_dns_precedence_hierarchy():
    engine = DomainPolicyEngine()
    engine.block_threats_enabled = True
    engine.block_adult_enabled = True
    engine.block_ads_trackers_enabled = True

    # Setup feeds
    engine.threat_blocklist.add("malware.com")
    engine.adult_blocklist.add("adult-site.com")
    engine.ads_trackers_blocklist.add("tracker.com")
    engine.user_blocklist.add("distraction.com")
    engine.user_allowlist.add("allowed.com")

    # 1. Threat block
    dec, reason = engine.evaluate("malware.com")
    assert dec == PolicyDecision.BLOCK_THREAT

    # 2. Subdomain of threat
    dec, _ = engine.evaluate("payload.sub.malware.com")
    assert dec == PolicyDecision.BLOCK_THREAT

    # 3. Allowlist cannot override threat
    engine.user_allowlist.add("malware.com")
    dec, _ = engine.evaluate("malware.com")
    assert dec == PolicyDecision.BLOCK_THREAT

    # 4. Allowlist DOES override adult/adblock category
    engine.adult_blocklist.add("friendly-art.com")
    engine.user_allowlist.add("friendly-art.com")
    dec, reason = engine.evaluate("friendly-art.com")
    assert dec == PolicyDecision.ALLOW
    assert reason == "user_allowlist"

    # 5. Adult block
    dec, _ = engine.evaluate("adult-site.com")
    assert dec == PolicyDecision.BLOCK_CATEGORY

    # 6. User personal blocklist
    dec, _ = engine.evaluate("distraction.com")
    assert dec == PolicyDecision.BLOCK_USER

    # 7. Adblock category
    dec, _ = engine.evaluate("tracker.com")
    assert dec == PolicyDecision.BLOCK_CATEGORY

    # 8. Clean benign domain
    dec, _ = engine.evaluate("wikipedia.org")
    assert dec == PolicyDecision.ALLOW
