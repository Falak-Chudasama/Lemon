"""
Lemon Desktop Configuration.
Manages file paths, server addresses, DNS settings, and default parameters.
"""
from pathlib import Path
from pydantic_settings import BaseSettings

PROJECT_ROOT = Path(__file__).resolve().parent.parent.parent
STORAGE_DIR = PROJECT_ROOT / "storage"
DATA_DIR = PROJECT_ROOT / "data" / "blocklists"
STORAGE_DIR.mkdir(parents=True, exist_ok=True)
DATA_DIR.mkdir(parents=True, exist_ok=True)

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
    DATABASE_PATH: Path = STORAGE_DIR / "lemon.db"
    DATABASE_URL: str = f"sqlite+aiosqlite:///{STORAGE_DIR / 'lemon.db'}"

    # Activity Intelligence Defaults
    URL_GENERALIZATION_THRESHOLD_SECONDS: int = 300  # 5 minutes
    TAB_TITLE_PERSISTENCE_THRESHOLD_SECONDS: int = 300  # 5 minutes
    IDLE_TIMEOUT_SECONDS: int = 180  # 3 minutes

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
        "http://localhost:5173",
        "http://localhost:10000",
        "http://127.0.0.1:5173",
        "http://127.0.0.1:10000",
        "https://basket.jam",
        "http://basket.jam",
    ]

    class Config:
        env_prefix = "LEMON_"

settings = Settings()
