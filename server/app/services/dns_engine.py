"""
Lemon Domain Policy Engine.
Faithfully inherits the domain policy rules, threat intelligence feeds (HaGeZi TIF Mini),
adult content blocklists (HaGeZi Adult), adblock feeds (HaGeZi Multi PRO Mini),
and deterministic precedence hierarchy.
"""
import idna
import json
import logging
from enum import Enum
from pathlib import Path
from typing import Set, Optional, Collection, Tuple
from app.core.config import DATA_DIR
from app.core.database import AsyncSessionFactory
from app.models.db_models import DomainRuleModel, SettingsModel
from sqlalchemy import select

logger = logging.getLogger("lemon.dns_engine")


class PolicyDecision(str, Enum):
    ALLOW = "ALLOW"
    BLOCK_THREAT = "BLOCK_THREAT"
    BLOCK_USER = "BLOCK_USER"
    BLOCK_CATEGORY = "BLOCK_CATEGORY"


class DomainPolicyEngine:
    def __init__(self):
        self.user_allowlist: Set[str] = set()
        self.user_blocklist: Set[str] = set()
        self.threat_blocklist: Set[str] = set()
        self.adult_blocklist: Set[str] = set()
        self.ads_trackers_blocklist: Set[str] = set()

        self.block_threats_enabled: bool = True
        self.block_adult_enabled: bool = False
        self.block_ads_trackers_enabled: bool = False
        self.safe_search_enabled: bool = True
        self.youtube_restricted_enabled: bool = False

    @staticmethod
    def normalize_domain(raw_domain: str) -> Optional[str]:
        """
        Normalizes domains: strips whitespace, converts to lowercase,
        strips trailing dots, strips protocol/ports/paths/query params, and converts IDN to ASCII Punycode.
        """
        if not raw_domain:
            return None
        trimmed = str(raw_domain).strip().lower()
        if not trimmed:
            return None

        # Strip URL components if accidentally passed
        if "://" in trimmed:
            trimmed = trimmed.split("://", 1)[1]
        if "/" in trimmed:
            trimmed = trimmed.split("/", 1)[0]
        if ":" in trimmed:
            trimmed = trimmed.split(":", 1)[0]
        if "?" in trimmed:
            trimmed = trimmed.split("?", 1)[0]

        trimmed = trimmed.rstrip(".")
        if not trimmed or len(trimmed) > 253:
            return None

        try:
            punycode = idna.encode(trimmed).decode("ascii")
            return punycode
        except Exception:
            return trimmed

    def load_feeds_from_disk(self, data_dir: Path = DATA_DIR):
        """Loads threat, adult, and adblock blocklists from storage."""
        threat_path = data_dir / "threat_blocklist.txt"
        adult_path = data_dir / "adult_blocklist.txt"
        adblock_path = data_dir / "adblock_blocklist.txt"

        if threat_path.exists():
            count = self._load_file_into_set(threat_path, self.threat_blocklist)
            logger.info(f"Loaded {count} threat domains from {threat_path.name}")
        else:
            logger.warning(f"Threat feed not found at {threat_path}")

        if adult_path.exists():
            count = self._load_file_into_set(adult_path, self.adult_blocklist)
            logger.info(f"Loaded {count} adult domains from {adult_path.name}")

        if adblock_path.exists():
            count = self._load_file_into_set(adblock_path, self.ads_trackers_blocklist)
            logger.info(f"Loaded {count} adblock domains from {adblock_path.name}")

    async def load_from_db(self):
        """Loads user rules and category feed toggle preferences from local database."""
        try:
            async with AsyncSessionFactory() as session:
                # 1. Load feed toggles
                settings_res = await session.execute(select(SettingsModel))
                settings_rows = settings_res.scalars().all()
                for row in settings_rows:
                    try:
                        val = json.loads(row.value)
                        if row.key == "block_threats_enabled":
                            self.block_threats_enabled = bool(val)
                        elif row.key == "block_adult_enabled":
                            self.block_adult_enabled = bool(val)
                        elif row.key == "block_ads_trackers_enabled":
                            self.block_ads_trackers_enabled = bool(val)
                        elif row.key == "safe_search_enabled":
                            self.safe_search_enabled = bool(val)
                        elif row.key == "youtube_restricted_enabled":
                            self.youtube_restricted_enabled = bool(val)
                    except Exception:
                        pass

                # 2. Load user domain rules
                rules_res = await session.execute(select(DomainRuleModel).where(DomainRuleModel.is_enabled == True))
                rules = rules_res.scalars().all()
                self.user_allowlist.clear()
                self.user_blocklist.clear()
                for r in rules:
                    norm = self.normalize_domain(r.domain)
                    if norm:
                        if r.rule_type == "ALLOW":
                            self.user_allowlist.add(norm)
                        elif r.rule_type == "BLOCK":
                            self.user_blocklist.add(norm)

                logger.info(
                    f"Policy Engine DB reload complete: {len(self.user_allowlist)} user allows, "
                    f"{len(self.user_blocklist)} user blocks, threats={self.block_threats_enabled}, "
                    f"adult={self.block_adult_enabled}, ads={self.block_ads_trackers_enabled}"
                )
        except Exception as e:
            logger.warning(f"Failed to load policy rules from DB: {e}")

    def _load_file_into_set(self, filepath: Path, target_set: Set[str]) -> int:
        target_set.clear()
        count = 0
        with open(filepath, "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                line = line.strip()
                if not line or line.startswith("#") or line.startswith("!"):
                    continue
                # Handle hosts format (e.g. 0.0.0.0 domain.com or 127.0.0.1 domain.com)
                parts = line.split()
                domain_cand = parts[1] if len(parts) >= 2 and parts[0] in ("0.0.0.0", "127.0.0.1") else parts[0]
                norm = self.normalize_domain(domain_cand)
                if norm:
                    target_set.add(norm)
                    count += 1
        return count

    def update_user_rules(self, allowlist: Collection[str], blocklist: Collection[str]):
        """Updates user custom allowlist and blocklist."""
        self.user_allowlist.clear()
        self.user_blocklist.clear()
        for d in allowlist:
            norm = self.normalize_domain(d)
            if norm:
                self.user_allowlist.add(norm)
        for d in blocklist:
            norm = self.normalize_domain(d)
            if norm:
                self.user_blocklist.add(norm)

    def matches_rule(self, domain: str, rule_set: Set[str]) -> bool:
        """
        Checks if candidate domain matches rule or is a subdomain of rule.
        Walks domain labels from right to left.
        e.g., 'sub.example.com' matches rule 'example.com'.
        """
        if not rule_set or not domain:
            return False
        if domain in rule_set:
            return True

        # Walk labels right-to-left
        dot_idx = domain.find(".")
        while dot_idx >= 0:
            parent = domain[dot_idx + 1:]
            if parent in rule_set:
                return True
            dot_idx = domain.find(".", dot_idx + 1)
        return False

    def evaluate(self, raw_domain: str) -> Tuple[PolicyDecision, Optional[str]]:
        """
        Deterministic precedence evaluation matching Lemon Android specification:
        1. Built-in threat blocks (HaGeZi TIF Mini) -> BLOCK_THREAT
        2. User personal allowlist -> ALLOW (cannot override threat blocks)
        3. Adult content blocklist (HaGeZi NSFW) -> BLOCK_CATEGORY
        4. User personal blocklist -> BLOCK_USER
        5. Optional category lists (HaGeZi Multi PRO Mini) -> BLOCK_CATEGORY
        6. Allow and resolve -> ALLOW
        """
        domain = self.normalize_domain(raw_domain)
        if not domain:
            return PolicyDecision.ALLOW, None

        # Rule 1: Mandatory security threat blocks
        if self.block_threats_enabled and self.matches_rule(domain, self.threat_blocklist):
            return PolicyDecision.BLOCK_THREAT, "threat_intelligence"

        # Rule 2: User personal allowlist
        if self.matches_rule(domain, self.user_allowlist):
            return PolicyDecision.ALLOW, "user_allowlist"

        # Rule 3: Adult content blocklist
        if self.block_adult_enabled and self.matches_rule(domain, self.adult_blocklist):
            return PolicyDecision.BLOCK_CATEGORY, "adult_category"

        # Rule 4: User personal blocklist
        if self.matches_rule(domain, self.user_blocklist):
            return PolicyDecision.BLOCK_USER, "user_blocklist"

        # Rule 5: Optional Ads and Trackers category
        if self.block_ads_trackers_enabled and self.matches_rule(domain, self.ads_trackers_blocklist):
            return PolicyDecision.BLOCK_CATEGORY, "ads_trackers"

        return PolicyDecision.ALLOW, None


policy_engine = DomainPolicyEngine()
