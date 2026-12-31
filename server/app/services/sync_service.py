"""
Offline Sync Protocol Service for Lemon (Cherry-parity MongoDB backend).

Guarantees:
- Ordered, idempotent replay backed by the `sync_ops` unique `op_id` ledger.
- Safe retry without multi-document MongoDB transactions.
- Field-level Last-Write-Wins (LWW) using `field_timestamps` (naive UTC).
- Delete-wins tombstone protection (`deleted_at != None`) against stale edits,
  while allowing an explicitly newer `create` to re-snap / re-add a previously removed item.
- Returns a complete fresh snapshot of all Lemon Android state so reinstalling
  the app restores every snapped app, snapped site, DNS server, schedule, focus mode,
  quarantine, 30-day pending request, strict mode config, and preference.
"""
import logging
from datetime import date, datetime, timezone
from typing import Any, Dict, List, Optional, Tuple
from pymongo.errors import DuplicateKeyError

from app.core.mongo import get_mongo_db
from app.models.sync_models import (
    SyncOpResult,
    SyncOperation,
    SyncRequest,
    SyncResponse,
)

logger = logging.getLogger("lemon.sync")


def _to_naive_utc(dt: datetime) -> datetime:
    if dt.tzinfo is not None:
        return dt.astimezone(timezone.utc).replace(tzinfo=None)
    return dt


def _parse_iso_dt(value: Any) -> Optional[datetime]:
    if value is None:
        return None
    if isinstance(value, datetime):
        return _to_naive_utc(value)
    if isinstance(value, str):
        try:
            return _to_naive_utc(datetime.fromisoformat(value.replace("Z", "+00:00")))
        except ValueError:
            return None
    return None


def _serialize(obj: Any) -> Any:
    if isinstance(obj, datetime):
        return obj.isoformat() + "Z" if obj.tzinfo is None else obj.isoformat()
    if isinstance(obj, date):
        return obj.isoformat()
    if isinstance(obj, list):
        return [_serialize(x) for x in obj]
    if isinstance(obj, dict):
        return {k: _serialize(v) for k, v in obj.items() if k not in ("_id", "field_timestamps")}
    return obj


def _is_lww_winner(existing_doc: Dict[str, Any], field_name: str, incoming_ts: datetime) -> bool:
    fts = existing_doc.get("field_timestamps") or {}
    existing_ts = _parse_iso_dt(fts.get(field_name)) or _parse_iso_dt(existing_doc.get("updated_at_dt"))
    if existing_ts is None:
        return True
    return incoming_ts >= existing_ts


# Entity storage config: (collection_name, id_field, is_singleton, allowed_fields)
ENTITY_SPECS: Dict[str, Tuple[str, str, bool, List[str]]] = {
    "snapped_app": (
        "snapped_apps",
        "package_name",
        False,
        [
            "package_name",
            "application_name",
            "category",
            "first_snapped_at",
            "last_applied_at",
            "desired_state",
            "actual_state",
            "uninstall_blocked",
            "installation_state",
            "last_verified_at",
            "last_error",
            "created_at",
            "updated_at",
        ],
    ),
    "domain_rule": (
        "domain_rules",
        "domain",
        False,
        [
            "domain",
            "rule_type",
            "is_enabled",
            "source",
            "created_at",
            "updated_at",
        ],
    ),
    "dns_server": (
        "dns_servers",
        "id",
        False,
        [
            "id",
            "name",
            "protocol",
            "endpoint",
            "primary_ip",
            "secondary_ip",
            "port",
            "role",
            "schedule_mode",
            "is_enabled",
            "is_preset",
            "sort_order",
            "created_at",
            "updated_at",
        ],
    ),
    "dns_schedule": (
        "dns_schedule",
        "id",
        True,
        [
            "id",
            "enabled",
            "start_hour",
            "start_minute",
            "end_hour",
            "end_minute",
            "last_evaluated_at_epoch_millis",
        ],
    ),
    "dns_config": (
        "dns_config",
        "id",
        True,
        [
            "id",
            "manual_dns_enabled",
            "manual_dns_confirmed",
            "block_threats",
            "block_adult_content",
            "block_ads_trackers",
            "auto_update",
            "wifi_only",
            "dns_cache_enabled",
            "last_update_timestamp",
            "primary_upstream",
            "secondary_upstream",
            "custom_upstream_endpoint",
            "upstream_protocol",
            "safe_search_enabled",
            "youtube_restricted_enabled",
            "block_youtube_shorts",
            "consensus_mode",
        ],
    ),
    "focus_state": (
        "focus_state",
        "id",
        True,
        [
            "id",
            "is_active",
            "started_at_ms",
            "ends_at_ms",
            "duration_minutes",
            "label",
        ],
    ),
    "quarantine_state": (
        "quarantine_state",
        "id",
        True,
        [
            "id",
            "is_active",
            "start_time_epoch_millis",
            "duration_minutes",
            "end_time_epoch_millis",
            "selected_packages",
            "last_evaluated_epoch_millis",
        ],
    ),
    "domain_change_request": (
        "domain_change_requests",
        "request_id",
        False,
        [
            "request_id",
            "normalized_domain",
            "operation",
            "created_at_epoch_millis",
            "effective_at_epoch_millis",
            "status",
            "created_timezone_id",
            "last_evaluated_at_epoch_millis",
        ],
    ),
    "strict_mode_config": (
        "strict_mode_config",
        "id",
        True,
        [
            "id",
            "is_enabled",
            "passcode_hash",
            "passcode_salt",
            "unlock_delay_minutes",
            "unlock_request_timestamp",
            "temporary_unlock_until",
        ],
    ),
    "blocklist_source": (
        "blocklist_sources",
        "id",
        False,
        [
            "id",
            "name",
            "url",
            "version",
            "last_updated",
            "rule_count",
            "is_enabled",
            "category",
        ],
    ),
    "protection_config": (
        "protection_config",
        "id",
        True,
        [
            "id",
            "content_shield_enabled",
            "dns_provider_name",
            "dns_hostname",
            "self_protection_enabled",
            "disallow_config_private_dns",
            "disallow_config_vpn",
            "disallow_debugging",
            "disallow_unknown_sources",
            "disallow_safe_boot",
            "disallow_factory_reset",
            "disallow_apps_control",
            "updated_at",
        ],
    ),
    "android_settings": (
        "android_settings",
        "key",
        False,
        [
            "key",
            "value",
            "updated_at",
        ],
    ),
}


class LemonSyncService:
    @property
    def db(self):
        return get_mongo_db()

    async def process_sync(self, req: SyncRequest) -> SyncResponse:
        results: List[SyncOpResult] = []
        for op in req.ops:
            res = await self._process_single_op(req.client_id, op)
            results.append(res)

        snapshot = await self.build_snapshot() if req.include_snapshot else None
        return SyncResponse(
            results=results,
            serverTime=datetime.utcnow().isoformat() + "Z",
            snapshot=snapshot,
        )

    async def _record_op(
        self,
        client_id: str,
        op: SyncOperation,
        status: str,
        reason: Optional[str] = None,
    ) -> bool:
        doc = {
            "op_id": op.op_id,
            "client_id": client_id,
            "entity": op.entity,
            "record_id": op.record_id,
            "action": op.action,
            "status": status,
            "reason": reason,
            "edited_at": _to_naive_utc(op.edited_at),
            "processed_at": datetime.utcnow(),
        }
        try:
            await self.db.sync_ops.insert_one(doc)
            return True
        except DuplicateKeyError:
            return False

    async def _process_single_op(self, client_id: str, op: SyncOperation) -> SyncOpResult:
        existing_op = await self.db.sync_ops.find_one({"op_id": op.op_id})
        if existing_op:
            return SyncOpResult(
                opId=op.op_id,
                entity=op.entity,
                recordId=op.record_id,
                action=op.action,
                status="duplicate",
                reason=existing_op.get("reason") or "Already processed.",
            )

        edited_at = _to_naive_utc(op.edited_at)
        try:
            status, reason = await self._apply_generic_op(op, edited_at)
        except ValueError as exc:
            status, reason = "rejected", str(exc)
        except Exception as exc:
            logger.exception("Sync op %s (%s/%s) failed: %s", op.op_id, op.entity, op.record_id, exc)
            status, reason = "rejected", f"Internal error: {exc}"

        recorded = await self._record_op(client_id, op, status, reason)
        if not recorded:
            return SyncOpResult(
                opId=op.op_id,
                entity=op.entity,
                recordId=op.record_id,
                action=op.action,
                status="duplicate",
                reason="Already processed.",
            )

        return SyncOpResult(
            opId=op.op_id,
            entity=op.entity,
            recordId=op.record_id,
            action=op.action,
            status=status,  # type: ignore[arg-type]
            reason=reason,
        )

    async def _apply_generic_op(self, op: SyncOperation, edited_at: datetime) -> Tuple[str, Optional[str]]:
        spec = ENTITY_SPECS.get(op.entity)
        if not spec:
            return "rejected", f"Unsupported entity: {op.entity}"

        collection_name, id_field, is_singleton, allowed_fields = spec
        coll = self.db[collection_name]

        lookup_id: Any = op.record_id
        if is_singleton:
            try:
                lookup_id = int(op.record_id)
            except ValueError:
                lookup_id = 1

        existing = await coll.find_one({id_field: lookup_id})
        allowed_set = set(allowed_fields)

        if op.action == "delete":
            if is_singleton:
                return "rejected", f"Singleton entity '{op.entity}' cannot be deleted."
            if not existing:
                # Write a tombstone so an older delayed create from another device cannot resurrect it
                await coll.insert_one({
                    id_field: lookup_id,
                    "deleted_at": edited_at,
                    "updated_at_dt": edited_at,
                    "field_timestamps": {},
                })
                return "applied", "Tombstone recorded."
            prev_del = _parse_iso_dt(existing.get("deleted_at"))
            if prev_del is not None and edited_at <= prev_del:
                return "applied", "Already deleted."
            await coll.update_one(
                {id_field: lookup_id},
                {"$set": {"deleted_at": edited_at, "updated_at_dt": edited_at}},
            )
            return "applied", None

        # create or update
        if existing is not None:
            deleted_at = _parse_iso_dt(existing.get("deleted_at"))
            if deleted_at is not None:
                if op.action == "create" and edited_at > deleted_at:
                    # Explicitly newer re-snap / re-add resurrects the record cleanly
                    set_doc: Dict[str, Any] = {
                        id_field: lookup_id,
                        "deleted_at": None,
                        "updated_at_dt": edited_at,
                    }
                    fts = dict(existing.get("field_timestamps") or {})
                    for k, v in op.fields.items():
                        if k in allowed_set and k != id_field:
                            set_doc[k] = v
                            fts[k] = edited_at
                    set_doc["field_timestamps"] = fts
                    await coll.update_one({id_field: lookup_id}, {"$set": set_doc})
                    return "applied", "Re-created after prior delete."
                return "rejected", "Record was deleted (delete-wins)."

            # Field-level LWW merge
            set_updates: Dict[str, Any] = {}
            for k, v in op.fields.items():
                if k not in allowed_set or k == id_field:
                    continue
                if _is_lww_winner(existing, k, edited_at):
                    set_updates[k] = v
                    set_updates[f"field_timestamps.{k}"] = edited_at
            if not set_updates:
                return "applied", "No newer fields to apply."
            set_updates["updated_at_dt"] = max(
                edited_at,
                _parse_iso_dt(existing.get("updated_at_dt")) or edited_at,
            )
            await coll.update_one({id_field: lookup_id}, {"$set": set_updates})
            return "applied", None

        # Brand new record insert (handles both create and upsert-on-update for singletons/fresh DB)
        new_doc: Dict[str, Any] = {
            id_field: lookup_id,
            "deleted_at": None,
            "updated_at_dt": edited_at,
            "field_timestamps": {},
        }
        fts: Dict[str, datetime] = {}
        for k, v in op.fields.items():
            if k in allowed_set and k != id_field:
                new_doc[k] = v
                fts[k] = edited_at
        new_doc["field_timestamps"] = fts
        try:
            await coll.insert_one(new_doc)
            return "applied", None
        except DuplicateKeyError:
            # Concurrent race — retry update path once
            return await self._apply_generic_op(op, edited_at)

    async def build_snapshot(self) -> Dict[str, Any]:
        """Returns complete non-deleted Android state from MongoDB `lemon`."""
        async def _active_list(collection_name: str, sort_field: Optional[str] = None) -> List[Dict[str, Any]]:
            cursor = self.db[collection_name].find({"deleted_at": None})
            if sort_field:
                cursor = cursor.sort(sort_field, 1)
            docs = await cursor.to_list(length=5000)
            return [_serialize(d) for d in docs]

        async def _singleton(collection_name: str) -> Optional[Dict[str, Any]]:
            doc = await self.db[collection_name].find_one({"id": 1})
            return _serialize(doc) if doc else None

        return {
            "snapped_apps": await _active_list("snapped_apps", "package_name"),
            "domain_rules": await _active_list("domain_rules", "domain"),
            "dns_servers": await _active_list("dns_servers", "sort_order"),
            "dns_schedule": await _singleton("dns_schedule"),
            "dns_config": await _singleton("dns_config"),
            "focus_state": await _singleton("focus_state"),
            "quarantine_state": await _singleton("quarantine_state"),
            "domain_change_requests": await _active_list("domain_change_requests", "effective_at_epoch_millis"),
            "strict_mode_config": await _singleton("strict_mode_config"),
            "blocklist_sources": await _active_list("blocklist_sources", "id"),
            "protection_config": await _singleton("protection_config"),
            "android_settings": await _active_list("android_settings", "key"),
        }


sync_service = LemonSyncService()
