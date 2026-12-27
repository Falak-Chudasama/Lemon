"""
Lemon MongoDB Ecosystem Integration (Basket Suite Connection).
Primary persistent store for Android client sync & configuration backup (exact Cherry pattern).
"""
import asyncio
import logging
from typing import Any, Coroutine, Dict, Optional
from motor.motor_asyncio import AsyncIOMotorClient, AsyncIOMotorDatabase
from pymongo import ASCENDING
from app.core.config import settings

logger = logging.getLogger("lemon.mongo")

MONGO_URI = getattr(settings, "MONGO_URI", "mongodb://127.0.0.1:10000/lemon")
DATABASE_NAME = getattr(settings, "DATABASE_NAME", "lemon")


class MongoManager:
    def __init__(self):
        self._clients: Dict[int, AsyncIOMotorClient] = {}

    def get_client(self, uri: Optional[str] = None) -> AsyncIOMotorClient:
        try:
            loop = asyncio.get_running_loop()
            loop_id = id(loop)
        except RuntimeError:
            loop_id = 0

        if loop_id not in self._clients:
            target_uri = uri or settings.MONGO_URI or MONGO_URI
            self._clients[loop_id] = AsyncIOMotorClient(
                target_uri,
                serverSelectionTimeoutMS=3000,
                connectTimeoutMS=3000,
            )
        return self._clients[loop_id]

    @property
    def db(self) -> AsyncIOMotorDatabase:
        return self.get_client()[settings.DATABASE_NAME or DATABASE_NAME]

    def connect(self, uri: Optional[str] = None) -> AsyncIOMotorDatabase:
        return self.get_client(uri)[settings.DATABASE_NAME or DATABASE_NAME]

    def close(self):
        for client in self._clients.values():
            try:
                client.close()
            except Exception:
                pass
        self._clients.clear()
        logger.info("MongoDB Lemon connections closed.")

    async def is_healthy(self) -> bool:
        try:
            await asyncio.wait_for(self.db.command("ping"), timeout=2.0)
            return True
        except Exception as e:
            logger.warning("MongoDB Lemon health ping failed: %s", e)
            return False

    async def init_indexes(self):
        """Creates idempotent unique and query indexes for Lemon Android sync collections."""
        try:
            target_db = self.db

            async def _create():
                # Idempotent sync operation ledger (Cherry pattern)
                await target_db.sync_ops.create_index([("op_id", ASCENDING)], unique=True)
                await target_db.sync_ops.create_index([("client_id", ASCENDING)])

                # Android client authoritative sync collections
                await target_db.snapped_apps.create_index([("package_name", ASCENDING)], unique=True)
                await target_db.domain_rules.create_index([("domain", ASCENDING)], unique=True)
                await target_db.dns_servers.create_index([("id", ASCENDING)], unique=True)
                await target_db.dns_schedule.create_index([("id", ASCENDING)], unique=True)
                await target_db.dns_config.create_index([("id", ASCENDING)], unique=True)
                await target_db.focus_state.create_index([("id", ASCENDING)], unique=True)
                await target_db.quarantine_state.create_index([("id", ASCENDING)], unique=True)
                await target_db.domain_change_requests.create_index([("request_id", ASCENDING)], unique=True)
                await target_db.domain_change_requests.create_index([("normalized_domain", ASCENDING)])
                await target_db.strict_mode_config.create_index([("id", ASCENDING)], unique=True)
                await target_db.blocklist_sources.create_index([("id", ASCENDING)], unique=True)
                await target_db.protection_config.create_index([("id", ASCENDING)], unique=True)
                await target_db.android_settings.create_index([("key", ASCENDING)], unique=True)

                # Legacy desktop collections (indexes retained safely)
                await target_db.activity_sessions.create_index([("start_utc", -1)])
                await target_db.activity_sessions.create_index([("app_name", 1)])
                await target_db.raw_events.create_index([("timestamp_utc", -1)])
                await target_db.dns_queries.create_index([("timestamp_utc", -1)])

            await asyncio.wait_for(_create(), timeout=5.0)
            logger.info("MongoDB Lemon indexes verified.")
        except Exception as e:
            logger.warning("MongoDB Lemon initialization notice: %s", e)


mongo_manager = MongoManager()


def get_mongo_db() -> AsyncIOMotorDatabase:
    return mongo_manager.db


def fire_and_forget_mongo(coro: Coroutine[Any, Any, Any]):
    """Schedules a MongoDB write in the background without awaiting it on the critical path."""
    try:
        loop = asyncio.get_running_loop()
        task = loop.create_task(coro)
        task.add_done_callback(lambda t: t.exception() if not t.cancelled() and t.exception() else None)
    except Exception:
        pass
