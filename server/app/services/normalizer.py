"""
Lemon Intelligent URL Normalisation and Tab Title Persistence Engine.
Implements hierarchical recursive URL pattern discovery and thresholded title qualification.
"""
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple
from urllib.parse import urlparse, parse_qs
import re
import time

@dataclass
class UrlObservation:
    timestamp: float
    raw_url: str
    domain: str
    path_segments: List[str]
    query_params: Dict[str, List[str]]

@dataclass
class TabTitleObservation:
    current_title: str
    first_seen_timestamp: float
    last_seen_timestamp: float
    qualified: bool
    persisted_title: Optional[str] = None

class HierarchicalUrlNormalizer:
    def __init__(self, threshold_seconds: int = 300):
        self.threshold_seconds = threshold_seconds
        # Domain -> List of UrlObservation within threshold window
        self._history: Dict[str, List[UrlObservation]] = {}
        # Tab Key (e.g. browser:window:tab) -> TabTitleObservation
        self._tab_titles: Dict[str, TabTitleObservation] = {}

    def set_threshold(self, threshold_seconds: int):
        self.threshold_seconds = max(10, threshold_seconds)

    def clean_url(self, raw_url: str) -> Tuple[str, str, List[str], Dict[str, List[str]]]:
        """
        Parses URL into (domain, normalized_path_str, segments, query_params).
        """
        if not raw_url:
            return "", "", [], {}
        
        url = raw_url.strip()
        if not (url.startswith("http://") or url.startswith("https://")):
            url = "https://" + url

        try:
            parsed = urlparse(url)
            domain = (parsed.netloc or "").lower().split(":")[0]
            if domain.startswith("www."):
                domain = domain[4:]

            path = parsed.path or "/"
            # Split path into segments, ignoring empty parts
            segments = [seg for seg in path.strip("/").split("/") if seg]
            query_params = parse_qs(parsed.query)
            return domain, path, segments, query_params
        except Exception:
            return "unknown", "/", [], {}

    def normalize_url(self, raw_url: str, observation_time: Optional[float] = None) -> str:
        """
        Hierarchical recursive URL generalization algorithm.
        Generalizes changing path segments when variations are observed within threshold.
        """
        if observation_time is None:
            observation_time = time.time()

        domain, raw_path, segments, query = self.clean_url(raw_url)
        if not domain:
            return "unknown"

        # Apply specific domain intelligence rules first
        special_case = self._apply_domain_specific_rules(domain, segments, query)
        if special_case is not None:
            return special_case

        # Clean history older than threshold
        cutoff = observation_time - self.threshold_seconds
        domain_history = self._history.setdefault(domain, [])
        self._history[domain] = [obs for obs in domain_history if obs.timestamp >= cutoff]

        current_obs = UrlObservation(
            timestamp=observation_time,
            raw_url=raw_url,
            domain=domain,
            path_segments=segments,
            query_params=query
        )

        # Check against existing observations for hierarchical divergence
        generalized_segments = None
        for prev in self._history[domain]:
            # Compare segments
            div_idx = self._find_first_divergence(prev.path_segments, segments)
            if div_idx is not None:
                # Segment diverged within threshold -> Generalize from divergence index
                # e.g., ['a', 'b', 'c1'] vs ['a', 'b', 'c2'] -> div_idx = 2 -> ['a', 'b', '*']
                # e.g., ['a', 'b1', 'c'] vs ['a', 'b2', 'c'] -> div_idx = 1 -> ['a', '*']
                gen = segments[:div_idx] + ["*"]
                if generalized_segments is None or len(gen) < len(generalized_segments):
                    generalized_segments = gen

        # Record this observation
        self._history[domain].append(current_obs)

        if generalized_segments is not None:
            path_str = "/" + "/".join(generalized_segments)
            return f"{domain}{path_str}"

        # If no variation observed yet, return clean path
        if not segments:
            return domain
        return f"{domain}/{'/'.join(segments)}"

    def _find_first_divergence(self, seg_a: List[str], seg_b: List[str]) -> Optional[int]:
        """
        Finds the first index where seg_a and seg_b diverge.
        Returns None if they are identical.
        """
        min_len = min(len(seg_a), len(seg_b))
        for i in range(min_len):
            if seg_a[i] != seg_b[i]:
                return i
        if len(seg_a) != len(seg_b):
            return min_len
        return None

    def _apply_domain_specific_rules(self, domain: str, segments: List[str], query: Dict[str, List[str]]) -> Optional[str]:
        """Domain-specific intelligence for YouTube, GitHub, LeetCode, ChatGPT, etc."""
        # YouTube
        if "youtube.com" in domain or domain == "youtu.be":
            if segments and segments[0].lower() == "shorts":
                return "youtube.com/shorts/*"
            if segments and segments[0].lower() == "watch":
                return "youtube.com/watch"
            if not segments:
                return "youtube.com"
            return f"youtube.com/{segments[0]}"

        # ChatGPT
        if "chatgpt.com" in domain or "openai.com" in domain:
            if segments and segments[0] == "c" and len(segments) > 1:
                return f"{domain}/c/*"

        # LeetCode
        if "leetcode.com" in domain:
            if len(segments) >= 2 and segments[0] == "problems":
                return "leetcode.com/problems/*"

        # GitHub: keep owner / repo distinct, generalize deep sub-paths if any
        if "github.com" in domain:
            if len(segments) > 2 and segments[2] in ["issues", "pull", "commit", "blob", "tree"]:
                return f"github.com/{segments[0]}/{segments[1]}/{segments[2]}/*"

        return None

    def process_tab_title(
        self,
        tab_key: str,
        current_title: str,
        observation_time: Optional[float] = None
    ) -> Optional[str]:
        """
        Processes tab title persistence.
        A title must persist for at least threshold_seconds before being committed
        as a retained title observation.
        """
        if not current_title or not current_title.strip():
            return None

        clean_title = current_title.strip()
        if observation_time is None:
            observation_time = time.time()

        obs = self._tab_titles.get(tab_key)

        if not obs:
            # First observation of this tab
            self._tab_titles[tab_key] = TabTitleObservation(
                current_title=clean_title,
                first_seen_timestamp=observation_time,
                last_seen_timestamp=observation_time,
                qualified=False,
                persisted_title=None
            )
            return None

        if obs.current_title == clean_title:
            obs.last_seen_timestamp = observation_time
            duration = obs.last_seen_timestamp - obs.first_seen_timestamp
            if duration >= self.threshold_seconds:
                obs.qualified = True
                obs.persisted_title = clean_title
                return clean_title
            return obs.persisted_title

        # Title changed
        # If previous title reached qualification, we record it
        previous_persisted = obs.persisted_title if obs.qualified else None

        # Reset observation for the new title
        self._tab_titles[tab_key] = TabTitleObservation(
            current_title=clean_title,
            first_seen_timestamp=observation_time,
            last_seen_timestamp=observation_time,
            qualified=False,
            persisted_title=previous_persisted
        )
        return previous_persisted

    def close_tab(self, tab_key: str) -> Optional[str]:
        """Called when a tab is closed. Returns qualified title if any."""
        obs = self._tab_titles.pop(tab_key, None)
        if obs and obs.qualified:
            return obs.persisted_title
        return None

url_normalizer = HierarchicalUrlNormalizer()
