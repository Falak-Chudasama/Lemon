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
        "id": "cloudflare",
        "name": "Cloudflare Standard",
        "hostname": "1.1.1.1",
        "primary_ip": "1.1.1.1",
        "secondary_ip": "1.0.0.1",
        "doh_url": "https://cloudflare-dns.com/dns-query",
        "category": "Fast Neutral",
        "description": "Ultra-low latency neutral resolver. Lets Lemon's local toggles control all filtering.",
        "overrides_local_toggles": False,
        "override_note": None,
    },
    {
        "id": "cloudflare_security",
        "name": "Cloudflare Security",
        "hostname": "security.cloudflare-dns.com",
        "primary_ip": "1.1.1.2",
        "secondary_ip": "1.0.0.2",
        "doh_url": "https://security.cloudflare-dns.com/dns-query",
        "category": "Malware Defense",
        "description": "Blocks malware and phishing upstream without overriding Adult or Ads toggles.",
        "overrides_local_toggles": False,
        "override_note": None,
    },
    {
        "id": "quad9",
        "name": "Quad9 Threat Defense",
        "hostname": "dns.quad9.net",
        "primary_ip": "9.9.9.9",
        "secondary_ip": "149.112.112.112",
        "doh_url": "https://dns.quad9.net/dns-query",
        "category": "Privacy & Security",
        "description": "Malware and phishing threat intelligence without overriding Adult or Ads toggles.",
        "overrides_local_toggles": False,
        "override_note": None,
    },
    {
        "id": "adguard_default",
        "name": "AdGuard Standard",
        "hostname": "dns.adguard-dns.com",
        "primary_ip": "94.140.14.14",
        "secondary_ip": "94.140.15.15",
        "doh_url": "https://dns.adguard-dns.com/dns-query",
        "category": "Ad & Tracker Proof",
        "description": "Blocks ads, trackers, and phishing upstream (even if Ads & Trackers toggle is OFF).",
        "overrides_local_toggles": True,
        "override_note": "Upstream enforces Ads & Trackers blocking even if the local toggle is OFF.",
    },
    {
        "id": "adguard_family",
        "name": "AdGuard Family",
        "hostname": "family.adguard-dns.com",
        "primary_ip": "94.140.14.15",
        "secondary_ip": "94.140.15.16",
        "doh_url": "https://family.adguard-dns.com/dns-query",
        "category": "Family & Strict",
        "description": "Enforces Adult, YouTube Restricted, and Ad blocking upstream (overrides OFF toggles).",
        "overrides_local_toggles": True,
        "override_note": "Upstream enforces Adult, YouTube Restricted & Ads blocking even if local toggles are OFF.",
    }
]

def is_valid_ipv4(val: str) -> bool:
    parts = val.strip().split(".")
    if len(parts) != 4:
        return False
    for p in parts:
        if not p.isdigit() or len(p) > 3:
            return False
        num = int(p)
        if num < 0 or num > 255:
            return False
    return True

class UpstreamManager:
    def __init__(self):
        # Default to neutral Cloudflare so Lemon's local toggles govern filtering accurately
        self.shield_upstream_id = "cloudflare"
        self.shield_custom_ip = ""

        # Always-on defaults to False so pausing Shield cleanly restores DHCP
        self.always_on_enabled = False
        self.always_on_upstream_id = "cloudflare_security"
        self.always_on_custom_ip = ""

    def get_presets(self) -> List[Dict[str, Any]]:
        return UPSTREAM_PRESETS

    def find_preset(self, preset_id: str) -> Optional[Dict[str, Any]]:
        for p in UPSTREAM_PRESETS:
            if p["id"] == preset_id or p["hostname"] == preset_id:
                return p
        return None

    def resolve_custom_hostname_direct(self, hostname: str) -> Optional[str]:
        """Resolves a custom upstream hostname directly via 1.1.1.1 / 8.8.8.8 to avoid local DNS loop."""
        import dns.message
        import dns.query
        import dns.rdatatype
        for bootstrap_ip in ("1.1.1.1", "8.8.8.8"):
            try:
                q = dns.message.make_query(hostname, "A")
                resp = dns.query.udp(q, bootstrap_ip, timeout=1.5)
                for rrset in resp.answer:
                    if rrset.rdtype == dns.rdatatype.A:
                        for rdata in rrset:
                            ip = str(rdata.address)
                            if is_valid_ipv4(ip):
                                return ip
            except Exception:
                continue
        return None

    def resolve_target(self, preset_id: str, custom_val: Optional[str] = None) -> Tuple[str, str, str, str, Optional[str]]:
        """
        Returns (id, name, primary_ip, secondary_ip, doh_url).
        Never returns an unresolved hostname as primary_ip (prevents DNS loops).
        """
        if preset_id == "custom" and custom_val:
            val = custom_val.strip()
            for p in UPSTREAM_PRESETS:
                if val.lower() == p["hostname"].lower() or val == p["primary_ip"]:
                    return p["id"], p["name"], p["primary_ip"], p["secondary_ip"], p.get("doh_url")
            if is_valid_ipv4(val):
                return "custom", f"Custom ({val})", val, "1.1.1.1", None
            resolved_ip = self.resolve_custom_hostname_direct(val)
            if resolved_ip:
                return "custom", f"Custom ({val})", resolved_ip, "1.1.1.1", None
            # Safe fallback IP instead of returning an unresolvable hostname
            logger.warning(f"Custom upstream '{val}' is not a valid IPv4 or resolvable hostname; falling back to 1.1.1.1")
            return "custom", f"Custom ({val} -> 1.1.1.1 fallback)", "1.1.1.1", "1.0.0.1", "https://cloudflare-dns.com/dns-query"

        preset = self.find_preset(preset_id)
        if preset:
            return preset["id"], preset["name"], preset["primary_ip"], preset["secondary_ip"], preset.get("doh_url")

        default_preset = UPSTREAM_PRESETS[0]
        return (
            default_preset["id"],
            default_preset["name"],
            default_preset["primary_ip"],
            default_preset["secondary_ip"],
            default_preset.get("doh_url"),
        )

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
        u_id, u_name, u_ip, u_sec, u_doh = self.resolve_target(self.shield_upstream_id, self.shield_custom_ip)
        preset = self.find_preset(u_id) or {}
        return {
            "id": u_id,
            "name": u_name,
            "primary_ip": u_ip,
            "secondary_ip": u_sec,
            "doh_url": u_doh,
            "custom_val": self.shield_custom_ip,
            "overrides_local_toggles": bool(preset.get("overrides_local_toggles", False)),
            "override_note": preset.get("override_note"),
        }

    def get_always_on_upstream_info(self) -> Dict[str, Any]:
        u_id, u_name, u_ip, u_sec, u_doh = self.resolve_target(self.always_on_upstream_id, self.always_on_custom_ip)
        return {
            "id": u_id,
            "name": u_name,
            "primary_ip": u_ip,
            "secondary_ip": u_sec,
            "doh_url": u_doh,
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
