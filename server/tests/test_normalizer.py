"""
Unit tests for Lemon Intelligent URL Normalisation and Tab Title Persistence Engine.
Validates hierarchical recursive generalization and thresholded title qualification.
"""
import pytest
from app.services.normalizer import HierarchicalUrlNormalizer

def test_hierarchical_url_generalization_deepest_segment():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)
    t0 = 1000.0

    # Observation 1: plum.com/a/b/c1
    u1 = normalizer.normalize_url("https://plum.com/a/b/c1", observation_time=t0)
    assert u1 == "plum.com/a/b/c1"

    # Observation 2: plum.com/a/b/c2 within 5 minutes (t0 + 60s)
    # Deepest segment c1 vs c2 diverged -> plum.com/a/b/*
    u2 = normalizer.normalize_url("https://plum.com/a/b/c2", observation_time=t0 + 60)
    assert u2 == "plum.com/a/b/*"

def test_hierarchical_url_generalization_middle_segment():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)
    t0 = 2000.0

    # Observation 1: plum.com/a/b1/c
    u1 = normalizer.normalize_url("https://plum.com/a/b1/c", observation_time=t0)
    assert u1 == "plum.com/a/b1/c"

    # Observation 2: plum.com/a/b2/c within threshold (t0 + 40s)
    # Middle segment b1 vs b2 diverged -> plum.com/a/*
    u2 = normalizer.normalize_url("https://plum.com/a/b2/c", observation_time=t0 + 40)
    assert u2 == "plum.com/a/*"

def test_unrelated_routes_and_different_domains():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)
    t0 = 3000.0

    # Route on domain A
    u1 = normalizer.normalize_url("https://apple.com/iphone/specs", observation_time=t0)
    assert u1 == "apple.com/iphone/specs"

    # Route on domain B
    u2 = normalizer.normalize_url("https://orange.com/pricing", observation_time=t0 + 10)
    assert u2 == "orange.com/pricing"

    # Completely different path on domain A after threshold
    u3 = normalizer.normalize_url("https://apple.com/macbook/pro", observation_time=t0 + 400)
    assert u3 == "apple.com/macbook/pro"

def test_threshold_boundary_expiration():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)
    t0 = 4000.0

    u1 = normalizer.normalize_url("https://plum.com/x/y/1", observation_time=t0)
    assert u1 == "plum.com/x/y/1"

    # Change happens at t0 + 350s (outside the 300s window)
    u2 = normalizer.normalize_url("https://plum.com/x/y/2", observation_time=t0 + 350)
    # Outside threshold -> Treated as separate stable path, not generalized with expired observation
    assert u2 == "plum.com/x/y/2"

def test_special_domains_youtube_and_chatgpt():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)

    # YouTube shorts
    yt_shorts = normalizer.normalize_url("https://www.youtube.com/shorts/osN0gcEn4sg")
    assert yt_shorts == "youtube.com/shorts/*"

    # YouTube watch
    yt_watch = normalizer.normalize_url("https://youtube.com/watch?v=dQw4w9WgXcQ")
    assert yt_watch == "youtube.com/watch"

    # ChatGPT conversation
    chatgpt = normalizer.normalize_url("https://chatgpt.com/c/673752e2-001c-800b")
    assert chatgpt == "chatgpt.com/c/*"

def test_tab_title_persistence():
    normalizer = HierarchicalUrlNormalizer(threshold_seconds=300)  # 5 minutes threshold
    tab_id = "browser:1:101"
    t0 = 10000.0

    # 1. Title visible for 30s -> do not persist
    title1 = normalizer.process_tab_title(tab_id, "Temporary Flash Title", observation_time=t0)
    assert title1 is None

    title1_check = normalizer.process_tab_title(tab_id, "Temporary Flash Title", observation_time=t0 + 30)
    assert title1_check is None

    # 2. Title visible for 2 minutes (120s) -> do not persist
    title2 = normalizer.process_tab_title(tab_id, "Quick Search Result", observation_time=t0 + 40)
    assert title2 is None

    title2_check = normalizer.process_tab_title(tab_id, "Quick Search Result", observation_time=t0 + 40 + 120)
    assert title2_check is None

    # 3. Title visible for 8 minutes (480s >= 300s threshold) -> persist!
    title3_start = normalizer.process_tab_title(tab_id, "Deep Technical Documentation", observation_time=t0 + 200)
    assert title3_start is None

    title3_matured = normalizer.process_tab_title(tab_id, "Deep Technical Documentation", observation_time=t0 + 200 + 480)
    assert title3_matured == "Deep Technical Documentation"
