"""
Tests for Lemon passive MongoDB sync service (Cherry-parity protocol).
Uses an isolated in-memory fake MongoDB collection implementation so tests
never pollute the live `lemon` database.
"""
from datetime import datetime, timedelta, timezone
import pytest
from pymongo.errors import DuplicateKeyError

from app.models.sync_models import SyncOperation, SyncRequest
from app.services.sync_service import LemonSyncService


class FakeCursor:
    def __init__(self, docs):
        self._docs = list(docs)

    def sort(self, field, direction=1):
        self._docs.sort(key=lambda d: (d.get(field) is None, d.get(field)), reverse=(direction < 0))
        return self

    async def to_list(self, length=5000):
        return self._docs[:length]


class FakeCollection:
    def __init__(self, unique_key=None):
        self._docs = []
        self._unique_key = unique_key

    def _matches(self, doc, query):
        for k, v in query.items():
            if v is None:
                if doc.get(k) is not None:
                    return False
            elif doc.get(k) != v:
                return False
        return True

    async def find_one(self, query):
        for d in self._docs:
            if self._matches(d, query):
                return dict(d)
        return None

    def find(self, query):
        return FakeCursor([dict(d) for d in self._docs if self._matches(d, query)])

    async def insert_one(self, doc):
        if self._unique_key and any(d.get(self._unique_key) == doc.get(self._unique_key) for d in self._docs):
            raise DuplicateKeyError("duplicate key")
        self._docs.append(dict(doc))

    async def update_one(self, query, update):
        for d in self._docs:
            if self._matches(d, query):
                for k, v in update.get("$set", {}).items():
                    if "." in k:
                        parent, child = k.split(".", 1)
                        d.setdefault(parent, {})[child] = v
                    else:
                        d[k] = v
                return


class FakeDB:
    def __init__(self):
        self._colls = {
            "sync_ops": FakeCollection("op_id"),
            "snapped_apps": FakeCollection("package_name"),
            "domain_rules": FakeCollection("domain"),
            "dns_servers": FakeCollection("id"),
            "dns_schedule": FakeCollection("id"),
            "dns_config": FakeCollection("id"),
            "focus_state": FakeCollection("id"),
            "quarantine_state": FakeCollection("id"),
            "domain_change_requests": FakeCollection("request_id"),
            "strict_mode_config": FakeCollection("id"),
            "blocklist_sources": FakeCollection("id"),
            "protection_config": FakeCollection("id"),
            "android_settings": FakeCollection("key"),
        }

    def __getattr__(self, name):
        return self._colls[name]

    def __getitem__(self, name):
        return self._colls[name]


class TestableSyncService(LemonSyncService):
    def __init__(self, fake_db):
        self._fake_db = fake_db

    @property
    def db(self):
        return self._fake_db


@pytest.mark.asyncio
async def test_sync_idempotency_and_snapshot():
    svc = TestableSyncService(FakeDB())
    t1 = datetime(2026, 12, 27, 6, 0, 0, tzinfo=timezone.utc)
    req = SyncRequest(
        clientId="android-test",
        ops=[
            SyncOperation(
                opId="op-1",
                entity="snapped_app",
                recordId="com.instagram.android",
                action="create",
                fields={
                    "package_name": "com.instagram.android",
                    "application_name": "Instagram",
                    "category": "Social",
                    "desired_state": "SUSPENDED",
                    "actual_state": "SNAPPED",
                },
                editedAt=t1,
            ),
            SyncOperation(
                opId="op-2",
                entity="dns_server",
                recordId="srv-adguard-fam",
                action="create",
                fields={
                    "id": "srv-adguard-fam",
                    "name": "AdGuard Family",
                    "protocol": "DOH",
                    "endpoint": "https://family.adguard-dns.com/dns-query",
                    "primary_ip": "94.140.14.15",
                    "port": 443,
                    "role": "FILTER",
                    "schedule_mode": "FOCUS_NIGHT",
                    "is_enabled": True,
                    "sort_order": 0,
                },
                editedAt=t1,
            ),
        ],
        includeSnapshot=True,
    )

    resp1 = await svc.process_sync(req)
    assert [r.status for r in resp1.results] == ["applied", "applied"]
    assert len(resp1.snapshot["snapped_apps"]) == 1
    assert len(resp1.snapshot["dns_servers"]) == 1

    # Re-sending identical op_ids returns duplicate safely
    resp2 = await svc.process_sync(req)
    assert [r.status for r in resp2.results] == ["duplicate", "duplicate"]
    assert len(resp2.snapshot["snapped_apps"]) == 1


@pytest.mark.asyncio
async def test_sync_lww_delete_wins_and_resnap():
    svc = TestableSyncService(FakeDB())
    t1 = datetime(2026, 12, 27, 6, 0, 0, tzinfo=timezone.utc)
    t2 = t1 + timedelta(minutes=5)
    t3 = t1 + timedelta(minutes=10)
    t4 = t1 + timedelta(minutes=15)

    # Create at t1
    await svc.process_sync(SyncRequest(clientId="a", ops=[
        SyncOperation(
            opId="c1",
            entity="domain_rule",
            recordId="reddit.com",
            action="create",
            fields={"domain": "reddit.com", "rule_type": "BLOCK", "is_enabled": True, "source": "USER"},
            editedAt=t1,
        )
    ]))

    # Delete at t2
    await svc.process_sync(SyncRequest(clientId="a", ops=[
        SyncOperation(opId="d1", entity="domain_rule", recordId="reddit.com", action="delete", fields={}, editedAt=t2)
    ]))
    snap = await svc.build_snapshot()
    assert snap["domain_rules"] == []

    # Stale update at t1+1m rejected (delete-wins)
    r_stale = await svc.process_sync(SyncRequest(clientId="b", ops=[
        SyncOperation(
            opId="u-stale",
            entity="domain_rule",
            recordId="reddit.com",
            action="update",
            fields={"is_enabled": False},
            editedAt=t1 + timedelta(minutes=1),
        )
    ]))
    assert r_stale.results[0].status == "rejected"

    # Newer explicit create at t3 re-snaps the domain
    r_resnap = await svc.process_sync(SyncRequest(clientId="a", ops=[
        SyncOperation(
            opId="c2",
            entity="domain_rule",
            recordId="reddit.com",
            action="create",
            fields={"domain": "reddit.com", "rule_type": "BLOCK", "is_enabled": True, "source": "USER"},
            editedAt=t3,
        )
    ]))
    assert r_resnap.results[0].status == "applied"
    assert len(r_resnap.snapshot["domain_rules"]) == 1

    # Older update at t2 ignored by LWW, newer update at t4 wins
    await svc.process_sync(SyncRequest(clientId="b", ops=[
        SyncOperation(
            opId="u-old",
            entity="domain_rule",
            recordId="reddit.com",
            action="update",
            fields={"is_enabled": False},
            editedAt=t2,
        ),
        SyncOperation(
            opId="u-new",
            entity="domain_rule",
            recordId="reddit.com",
            action="update",
            fields={"source": "SNAP"},
            editedAt=t4,
        ),
    ]))
    final = await svc.build_snapshot()
    assert final["domain_rules"][0]["is_enabled"] is True
    assert final["domain_rules"][0]["source"] == "SNAP"


@pytest.mark.asyncio
async def test_singleton_upsert_schedule_and_focus():
    svc = TestableSyncService(FakeDB())
    t1 = datetime(2026, 12, 27, 7, 0, 0, tzinfo=timezone.utc)
    resp = await svc.process_sync(SyncRequest(clientId="android", ops=[
        SyncOperation(
            opId="sched-1",
            entity="dns_schedule",
            recordId="1",
            action="update",
            fields={"enabled": True, "start_hour": 23, "start_minute": 0, "end_hour": 6, "end_minute": 0},
            editedAt=t1,
        ),
        SyncOperation(
            opId="focus-1",
            entity="focus_state",
            recordId="1",
            action="update",
            fields={"is_active": True, "duration_minutes": 45, "label": "Deep Work"},
            editedAt=t1,
        ),
    ]))
    assert [r.status for r in resp.results] == ["applied", "applied"]
    assert resp.snapshot["dns_schedule"]["start_hour"] == 23
    assert resp.snapshot["focus_state"]["duration_minutes"] == 45
