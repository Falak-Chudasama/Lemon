"""
Lemon Desktop FastAPI Application Entrypoint.
Orchestrates lifespan startup, CORS configuration, SQLite database initialization,
feed ingestion, authoritative DNS resolver initialization, and routing.
"""
import atexit
from contextlib import asynccontextmanager
import logging
import signal
import sys
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from app.core.config import settings
from app.core.database import init_db
from app.services.dns_engine import policy_engine
from app.services.dns_server import dns_server
from app.services.dns_windows import emergency_reset_sync
from app.services.quarantine_manager import quarantine_manager
from app.services.activity_service import activity_engine
from app.routes.system import router as system_router
from app.routes.dns import router as dns_router
from app.routes.activity import router as activity_router
from app.routes.quarantine import router as quarantine_router
from app.routes.settings import router as settings_router
from app.routes.websocket import router as ws_router

logger = logging.getLogger("lemon")
logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(name)s: %(message)s")

# Register non-negotiable Wi-Fi safety fail-safe recovery handlers
atexit.register(emergency_reset_sync)

if sys.platform == "win32":
    try:
        import win32api

        def _console_ctrl_handler(ctrl_type):
            logger.warning(f"Windows console control signal {ctrl_type} received. Reverting physical adapter DNS...")
            emergency_reset_sync()
            return False  # Let default Windows handler proceed

        win32api.SetConsoleCtrlHandler(_console_ctrl_handler, True)
    except Exception as e:
        logger.debug(f"Could not register Win32 console control handler: {e}")


@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info("Initializing Lemon Desktop engine...")
    # 1. Initialize SQLite Database & Pragmas
    await init_db()

    # 1b. Initialize MongoDB Lemon database (Basket Connection)
    try:
        from app.core.mongo import mongo_manager
        await mongo_manager.init_indexes()
        logger.info("MongoDB Lemon connection initialized for Basket Connection.")
    except Exception as e:
        logger.warning(f"MongoDB Lemon initialization warning: {e}")

    # 2. Ingest DNS threat feeds and blocklists from disk
    try:
        policy_engine.load_feeds_from_disk()
    except Exception as e:
        logger.error(f"Error loading DNS feeds: {e}")

    # 2b. Load user rules and feed toggles from database
    try:
        await policy_engine.load_from_db()
    except Exception as e:
        logger.error(f"Error loading rules and settings from DB: {e}")

    # 3. Reload active Quarantines
    await quarantine_manager.reload_from_db()

    # 4. Start authoritative DNS Resolver on port 53 (Dual-Stack 127.0.0.6 and ::1)
    try:
        await dns_server.start()
    except Exception as e:
        dns_server.is_running = False
        logger.error(
            f"Could not bind authoritative DNS on port {settings.DNS_PORT}: {e}. "
            "DNS service is disabled; physical network adapters will not be routed to local DNS until resolved."
        )

    # 4b. Restore persistent DNS protection state & physical adapter routing from DB
    try:
        from app.routes.dns import restore_dns_state_on_startup
        await restore_dns_state_on_startup()
    except Exception as e:
        logger.error(f"Error restoring DNS state on startup: {e}")

    # 5. Start background desktop activity collector if enabled
    collector_proc = None
    if getattr(settings, "ENABLE_PYTHON_COLLECTOR", True):
        try:
            from pathlib import Path
            import subprocess
            collector_script = Path(__file__).resolve().parent.parent.parent / "collector" / "collector.py"
            if collector_script.exists():
                logger.info("Starting background Windows activity collector...")
                flags = subprocess.CREATE_NO_WINDOW if sys.platform == "win32" else 0
                collector_proc = subprocess.Popen(
                    [sys.executable, str(collector_script)],
                    creationflags=flags
                )
        except Exception as exc:
            logger.warning(f"Could not start background activity collector: {exc}")
    else:
        logger.info("Python activity collector disabled via configuration (C# native collector active).")

    yield

    logger.info("Shutting down Lemon Desktop engine...")
    if collector_proc:
        try:
            collector_proc.terminate()
        except Exception:
            pass

    # Flush active activity sessions
    try:
        await activity_engine.flush()
    except Exception as e:
        logger.warning(f"Activity flush error on shutdown: {e}")

    # Stop DNS server & managed watchdog
    try:
        from app.services.dns_windows import windows_dns_enforcer
        windows_dns_enforcer.stop_watchdog()
    except Exception:
        pass

    try:
        await dns_server.stop()
    except Exception as e:
        logger.warning(f"DNS server stop error on shutdown: {e}")

    # Revert physical adapter DNS to protect Wi-Fi connectivity
    try:
        emergency_reset_sync()
    except Exception as e:
        logger.error(f"Emergency reset error on shutdown: {e}")

    logger.info("Lemon shutdown complete.")


app = FastAPI(
    title="Lemon Desktop Activity Intelligence & DNS Firewall API",
    description="Local-first Windows activity intelligence engine, RFC 1035 DNS firewall, and behavioural self-control platform.",
    version="1.0.0",
    lifespan=lifespan
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.CORS_ORIGINS,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Include Routers
app.include_router(system_router)
app.include_router(dns_router)
app.include_router(activity_router)
app.include_router(quarantine_router)
app.include_router(settings_router)
app.include_router(ws_router)


@app.get("/")
async def root():
    return {
        "service": "lemon-desktop",
        "version": "1.0.0",
        "status": "online",
        "docs_url": "/docs",
    }
