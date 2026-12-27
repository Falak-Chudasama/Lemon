"""
Lemon Desktop Configuration.
Manages file paths, server addresses, DNS settings, and default parameters.
Moves SQLite WAL and dynamic icon caches out of OneDrive to %LOCALAPPDATA% to prevent lock contention.
"""
import os
import shutil
from pathlib import Path
from pydantic_settings import BaseSettings

PROJECT_ROOT = Path(__file__).resolve().parent.parent.parent

# Resolve non-OneDrive local storage directory
LOCAL_APPDATA = os.environ.get("LOCALAPPDATA")
if LOCAL_APPDATA:
    LEMON_DATA_DIR = Path(LOCAL_APPDATA) / "Basket" / "lemon"
else:
    LEMON_DATA_DIR = Path.home() / "AppData" / "Local" / "Basket" / "lemon"

STORAGE_DIR = LEMON_DATA_DIR
ICONS_CACHE_DIR = LEMON_DATA_DIR / "icons"
DATA_DIR = PROJECT_ROOT / "data" / "blocklists"

STORAGE_DIR.mkdir(parents=True, exist_ok=True)
ICONS_CACHE_DIR.mkdir(parents=True, exist_ok=True)
DATA_DIR.mkdir(parents=True, exist_ok=True)

# Safe one-time migration from OneDrive project storage to %LOCALAPPDATA%
OLD_DB_PATH = PROJECT_ROOT / "storage" / "lemon.db"
NEW_DB_PATH = STORAGE_DIR / "lemon.db"
if not NEW_DB_PATH.exists() and OLD_DB_PATH.exists():
    try:
        shutil.copy2(OLD_DB_PATH, NEW_DB_PATH)
        for ext in ["-wal", "-shm"]:
            old_f = PROJECT_ROOT / "storage" / f"lemon.db{ext}"
            new_f = STORAGE_DIR / f"lemon.db{ext}"
            if old_f.exists():
                shutil.copy2(old_f, new_f)
    except Exception:
        pass

OLD_ICONS_DIR = PROJECT_ROOT / "storage" / "icons"
if OLD_ICONS_DIR.exists():
    try:
        for icon_file in OLD_ICONS_DIR.glob("*.png"):
            dest_file = ICONS_CACHE_DIR / icon_file.name
            if not dest_file.exists():
                shutil.copy2(icon_file, dest_file)
    except Exception:
        pass

class Settings(BaseSettings):
    # Service Network Bindings
    HOST: str = "127.0.0.6"
    PORT: int = 10000
    DNS_HOST: str = "127.0.0.6"
    DNS_PORT: int = 53
    DNS_TEST_PORT: int = 5353
    UPSTREAM_DNS_PRIMARY: str = "1.1.1.1"
    UPSTREAM_DNS_SECONDARY: str = "9.9.9.9"

    # Database
    DATABASE_PATH: Path = NEW_DB_PATH
    DATABASE_URL: str = f"sqlite+aiosqlite:///{NEW_DB_PATH.as_posix()}"
    ICONS_DIR: Path = ICONS_CACHE_DIR

    # Activity Intelligence Defaults
    URL_GENERALIZATION_THRESHOLD_SECONDS: int = 300  # 5 minutes
    TAB_TITLE_PERSISTENCE_THRESHOLD_SECONDS: int = 300  # 5 minutes
    IDLE_TIMEOUT_SECONDS: int = 180  # 3 minutes

    # Passive Sync-Only Mode (Android client sync via Tailscale; ZERO desktop/Windows side effects)
    SYNC_ONLY_MODE: bool = True
    ENABLE_DESKTOP_ENFORCEMENT: bool = False

    # MongoDB (Basket Suite Connection - matching Cherry)
    MONGO_URI: str = "mongodb://127.0.0.1:10000/lemon"
    DATABASE_NAME: str = "lemon"

    # Collector Selection (disabled in sync-only mode)
    ENABLE_PYTHON_COLLECTOR: bool = False

    # Content Filtering
    YOUTUBE_RESTRICTED_ENABLED: bool = False

    # Blackout Mandatory Schedule (23:00 to 06:00)
    BLACKOUT_START_HOUR: int = 23
    BLACKOUT_START_MINUTE: int = 0
    BLACKOUT_END_HOUR: int = 6
    BLACKOUT_END_MINUTE: int = 0

    # Strict Mode Defaults
    STRICT_MODE_COUNTDOWN_MINUTES: int = 15
    STRICT_MODE_TEMPORARY_WINDOW_MINUTES: int = 10
    PBKDF2_ITERATIONS: int = 100_000

    # Thirty-Day Delayed Request Duration
    THIRTY_DAY_DELAY_SECONDS: int = 30 * 24 * 3600  # 30 days

    # Retention Durations (Days)
    RETENTION_RAW_EVENTS_DAYS: int = 30
    RETENTION_SESSIONS_DAYS: int = 90
    RETENTION_DAILY_AGGREGATES_DAYS: int = 365
    RETENTION_DNS_QUERIES_DAYS: int = 7
    RETENTION_QUARANTINE_HISTORY_DAYS: int = 180
    RETENTION_AUDIT_LOG_DAYS: int = 365

    # Allowed CORS Origins
    CORS_ORIGINS: list[str] = [
        "http://lemon.jam",
        "https://lemon.jam",
        "http://api.lemon.jam",
        "https://api.lemon.jam",
        "http://127.0.0.6:10000",
        "http://127.0.0.6:5173",
        "http://127.0.0.6:5050",
        "http://127.0.0.6:5080",
        "http://localhost:5173",
        "http://localhost:10000",
        "http://localhost:5080",
        "http://127.0.0.1:5173",
        "http://127.0.0.1:10000",
        "http://127.0.0.1:5080",
        "https://leopard.tail067772.ts.net:8442",
        "https://basket.jam",
        "http://basket.jam",
    ]

    class Config:
        env_prefix = "LEMON_"

settings = Settings()
