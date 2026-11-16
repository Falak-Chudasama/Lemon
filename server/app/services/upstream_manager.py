"""
Lemon Upstream DNS Manager.
Coordinates configurable upstream resolvers, preset providers (AdGuard Family, AdGuard Standard,
Cloudflare Security, Quad9, Cloudflare Standard), always-on baseline upstream, and dynamic
switching between strict shield protection and baseline filtering without backdoor reversals.
"""
import re
import json
import logging
from typing import Dict, Any, List, Optional, Tuple
from app.core.config import settings
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import SettingsModel

logger = logging.getLogger("lemon.upstream_manager")

UPSTREAM_PRESETS: List[Dict[str, Any]] = [
    {
        "id": "adguard_family",
        "name": "AdGuard Family",
        "hostname": "family.adguard-dns.com",
        "primary_ip": "94.140.14.15",
        "secondary_ip": "94.140.15.16",
        "category": "Family & Strict",
        "description": "Blocks ads, trackers, and adult/explicit content; enforces SafeSearch."
    },
    {
        "id": "adguard_default",
        "name": "AdGuard Standard",
        "hostname": "dns.adguard-dns.com",
        "primary_ip": "94.140.14.14",
        "secondary_ip": "94.140.15.15",
        "category": "Ad & Tracker Proof",
        "description": "Blocks advertisements, surveillance trackers, and phishing domains."
    },
    {
        "id": "cloudflare_security",
        "name": "Cloudflare Security",
        "hostname": "security.cloudflare-dns.com",
        "primary_ip": "1.1.1.2",
        "secondary_ip": "1.0.0.2",
        "category": "Malware Defense",
        "description": "Automated zero-day malware, command-and-control, and phishing blocking."
    },
    {
        "id": "quad9",
        "name": "Quad9 Threat Defense",
        "hostname": "dns.quad9.net",
        "primary_ip": "9.9.9.9",
        "secondary_ip": "149.112.112.112",
        "category": "Privacy & Security",
        "description": "High-security global threat intelligence by Swiss Quad9 Foundation."
    },
    {
        "id": "cloudflare",
        "name": "Cloudflare Standard",
        "hostname": "1.1.1.1",
        "primary_ip": "1.1.1.1",
        "secondary_ip": "1.0.0.1",
        "category": "Fast Neutral",
        "description": "Ultra-low latency public DNS resolver without content filtering."
    }
]

IP_REGEX = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$")

class UpstreamManager:
    def __init__(self):
        # Default in-memory values matching user requirements
        # Shield defaults to stricter AdGuard Family
        self.shield_upstream_id = "adguard_family"
        self.shield_custom_ip = ""
        
        # Always-on defaults to AdGuard Standard for ad/tracker proofing
        self.always_on_enabled = True
        self.always_on_upstream_id = "adguard_default"
        self.always_on_custom_ip = ""

    def get_presets(self) -> List[Dict[str, Any]]:
        return UPSTREAM_PRESETS

    def find_preset(self, preset_id: str) -> Optional[Dict[str, Any]]:
        for p in UPSTREAM_PRESETS:
            if p["id"] == preset_id or p["hostname"] == preset_id:
                return p
        return None

    def resolve_target(self, preset_id: str, custom_val: Optional[str] = None) -> Tuple[str, str, str, str]:
        """
        Returns (id, name, primary_ip, secondary_ip).
        """
        if preset_id == "custom" and custom_val:
            val = custom_val.strip()
            # If user provided one of the known hostnames in custom input
            for p in UPSTREAM_PRESETS:
                if val.lower() == p["hostname"].lower():
                    return p["id"], p["name"], p["primary_ip"], p["secondary_ip"]
            # If user provided IP directly
            if IP_REGEX.match(val):
                return "custom", f"Custom ({val})", val, val
            # Fallback
            return "custom", f"Custom ({val})", val, "1.1.1.1"

        preset = self.find_preset(preset_id)
        if preset:
            return preset["id"], preset["name"], preset["primary_ip"], preset["secondary_ip"]

        # Default fallback
        family = UPSTREAM_PRESETS[0]
        return family["id"], family["name"], family["primary_ip"], family["secondary_ip"]

    async def load_settings(self):
        """Loads upstream configuration from database SettingsModel."""
        try:
            async with AsyncSessionFactory() as session:
                keys = [
                    "dns_shield_upstream_id",
                    "dns_shield_custom_ip",
                    "dns_always_on_enabled",
                    "dns_always_on_upstream_id",
                    "dns_always_on_custom_ip",
                ]
                for k in keys:
                    record = await session.get(SettingsModel, k)
                    if record and record.value:
                        try:
                            val = json.loads(record.value)
                            if k == "dns_shield_upstream_id":
                                self.shield_upstream_id = str(val)
                            elif k == "dns_shield_custom_ip":
                                self.shield_custom_ip = str(val)
                            elif k == "dns_always_on_enabled":
                                self.always_on_enabled = bool(val)
                            elif k == "dns_always_on_upstream_id":
                                self.always_on_upstream_id = str(val)
                            elif k == "dns_always_on_custom_ip":
                                self.always_on_custom_ip = str(val)
                        except Exception:
                            pass
        except Exception as exc:
            logger.warning(f"Could not load upstream settings: {exc}")

    async def save_settings(
        self,
        shield_id: Optional[str] = None,
        shield_custom: Optional[str] = None,
        always_on_enabled: Optional[bool] = None,
        always_on_id: Optional[str] = None,
        always_on_custom: Optional[str] = None,
    ):
        """Persists upstream configuration to database SettingsModel."""
        now = time_authority.now()
        async with AsyncSessionFactory() as session:
            updates = {}
            if shield_id is not None:
                self.shield_upstream_id = shield_id
                updates["dns_shield_upstream_id"] = shield_id
            if shield_custom is not None:
                self.shield_custom_ip = shield_custom
                updates["dns_shield_custom_ip"] = shield_custom
            if always_on_enabled is not None:
                self.always_on_enabled = always_on_enabled
                updates["dns_always_on_enabled"] = always_on_enabled
            if always_on_id is not None:
                self.always_on_upstream_id = always_on_id
                updates["dns_always_on_upstream_id"] = always_on_id
            if always_on_custom is not None:
                self.always_on_custom_ip = always_on_custom
                updates["dns_always_on_custom_ip"] = always_on_custom

            for k, val in updates.items():
                existing = await session.get(SettingsModel, k)
                if existing:
                    existing.value = json.dumps(val)
                    existing.updated_at = now
                else:
                    session.add(SettingsModel(key=k, value=json.dumps(val), updated_at=now))
            await session.commit()

        # Also persist to MongoDB Basket Connection
        try:
            from app.core.mongo import get_mongo_db
            mongo_db = get_mongo_db()
            for k, val in updates.items():
                await mongo_db.settings.update_one(
                    {"key": k},
                    {"$set": {"key": k, "value": val, "updated_at": now}},
                    upsert=True
                )
        except Exception:
            pass

    def get_shield_upstream_info(self) -> Dict[str, Any]:
        u_id, u_name, u_ip, u_sec = self.resolve_target(self.shield_upstream_id, self.shield_custom_ip)
        return {
            "id": u_id,
            "name": u_name,
            "primary_ip": u_ip,
            "secondary_ip": u_sec,
            "custom_val": self.shield_custom_ip,
        }

    def get_always_on_upstream_info(self) -> Dict[str, Any]:
        u_id, u_name, u_ip, u_sec = self.resolve_target(self.always_on_upstream_id, self.always_on_custom_ip)
        return {
            "id": u_id,
            "name": u_name,
            "primary_ip": u_ip,
            "secondary_ip": u_sec,
            "custom_val": self.always_on_custom_ip,
        }

    def get_status_payload(self) -> Dict[str, Any]:
        return {
            "presets": self.get_presets(),
            "shield_upstream": self.get_shield_upstream_info(),
            "always_on_enabled": self.always_on_enabled,
            "always_on_upstream": self.get_always_on_upstream_info(),
        }

upstream_manager = UpstreamManager()
