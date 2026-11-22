"""
Lemon MongoDB Ecosystem Integration (Basket Connection).
Provides best-effort background writes with strict 2000ms timeouts to ensure
Lemon local DNS, SQLite WAL, and API services never hang if MongoDB is unavailable.
"""
import asyncio
import logging
from typing import Optional, Dict, Any, Coroutine
from motor.motor_asyncio import AsyncIOMotorClient, AsyncIOMotorDatabase
from app.core.config import settings

logger = logging.getLogger("lemon.mongo")

MONGO_URI = getattr(settings, "MONGO_URI", "mongodb://127.0.0.1:10000/lemon")
DATABASE_NAME = "lemon"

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
            target_uri = uri or MONGO_URI
            self._clients[loop_id] = AsyncIOMotorClient(
                target_uri,
                serverSelectionTimeoutMS=2000,
                connectTimeoutMS=2000,
                maxIdleTimeMS=5000
            )
        return self._clients[loop_id]

    @property
    def db(self) -> AsyncIOMotorDatabase:
        return self.get_client()[DATABASE_NAME]

    async def init_indexes(self):
        """Initializes MongoDB indexes with a strict timeout to prevent startup hangs."""
        try:
            target_db = self.db
            # Use asyncio.wait_for to guarantee we never stall startup beyond 2 seconds
            async def _create():
                await target_db.domain_rules.create_index([("domain", 1)], unique=True)
                await target_db.activity_sessions.create_index([("start_utc", -1)])
                await target_db.activity_sessions.create_index([("app_name", 1)])
                await target_db.raw_events.create_index([("timestamp_utc", -1)])
                await target_db.dns_queries.create_index([("timestamp_utc", -1)])

            await asyncio.wait_for(_create(), timeout=2.5)
            logger.info("MongoDB Lemon indexes verified.")
        except Exception as e:
            logger.warning(f"MongoDB Lemon initialization notice (best-effort): {e}")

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
