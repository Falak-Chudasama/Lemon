"""
Lemon SQLite Database Engine.
Configures WAL mode, asynchronous sessions, and initial schema seeding.
"""
import json
import logging
from typing import AsyncGenerator
from sqlalchemy import event, text
from sqlalchemy.ext.asyncio import AsyncSession, create_async_engine, async_sessionmaker
from app.core.config import settings
from app.core.security import time_authority
from app.models.db_models import Base, SettingsModel, StrictModeModel

logger = logging.getLogger("lemon.database")

# Create Async SQLite Engine
engine = create_async_engine(
    settings.DATABASE_URL,
    echo=False,
    connect_args={"check_same_thread": False},
)

# Async session factory
AsyncSessionFactory = async_sessionmaker(
    bind=engine,
    class_=AsyncSession,
    expire_on_commit=False,
    autocommit=False,
    autoflush=False,
)

async def init_db() -> None:
    """Initialize database tables and configure SQLite WAL mode performance pragmas."""
    async with engine.begin() as conn:
        # SQLite WAL Performance Pragmas
        await conn.execute(text("PRAGMA journal_mode=WAL;"))
        await conn.execute(text("PRAGMA synchronous=NORMAL;"))
        await conn.execute(text("PRAGMA foreign_keys=ON;"))
        await conn.execute(text("PRAGMA busy_timeout=5000;"))
        
        # Create schema
        await conn.run_sync(Base.metadata.create_all)

        # Safe non-destructive column migrations for existing databases
        table_info = await conn.execute(text("PRAGMA table_info(activity_sessions);"))
        existing_cols = {row[1] for row in table_info.fetchall()}
        if "termination_reason" not in existing_cols:
            await conn.execute(text("ALTER TABLE activity_sessions ADD COLUMN termination_reason VARCHAR(64) DEFAULT 'NORMAL_TRANSITION';"))
    
    # Seed default settings and strict mode singleton
    async with AsyncSessionFactory() as session:
        # Ensure StrictMode singleton exists
        strict_result = await session.get(StrictModeModel, 1)
        if not strict_result:
            strict_entry = StrictModeModel(
                id=1,
                is_enabled=False,
                passcode_hash=None,
                passcode_salt=None,
                unlock_delay_minutes=settings.STRICT_MODE_COUNTDOWN_MINUTES,
                unlock_request_timestamp=0.0,
                temporary_unlock_until=0.0,
                updated_at=time_authority.now()
            )
            session.add(strict_entry)

        # Default Settings
        default_settings = {
            "url_generalization_threshold_seconds": settings.URL_GENERALIZATION_THRESHOLD_SECONDS,
            "tab_title_persistence_threshold_seconds": settings.TAB_TITLE_PERSISTENCE_THRESHOLD_SECONDS,
            "idle_timeout_seconds": settings.IDLE_TIMEOUT_SECONDS,
            "dns_protection_enabled": True,
            "block_threats_enabled": True,
            "block_adult_enabled": False,
            "block_ads_trackers_enabled": False,
            "youtube_restricted_enabled": False,
            "blackout_start": f"{settings.BLACKOUT_START_HOUR:02d}:{settings.BLACKOUT_START_MINUTE:02d}",
            "blackout_end": f"{settings.BLACKOUT_END_HOUR:02d}:{settings.BLACKOUT_END_MINUTE:02d}",
            "upstream_dns_primary": settings.UPSTREAM_DNS_PRIMARY,
            "upstream_dns_secondary": settings.UPSTREAM_DNS_SECONDARY,
            "data_retention_days": 90,
        }

        for key, val in default_settings.items():
            existing = await session.get(SettingsModel, key)
            if not existing:
                session.add(SettingsModel(
                    key=key,
                    value=json.dumps(val),
                    updated_at=time_authority.now()
                ))

        await session.commit()
    logger.info("Lemon SQLite database initialized successfully in WAL mode.")

async def get_db() -> AsyncGenerator[AsyncSession, None]:
    """FastAPI dependency for obtaining async database session."""
    async with AsyncSessionFactory() as session:
        try:
            yield session
        except Exception:
            await session.rollback()
            raise
        finally:
            await session.close()
