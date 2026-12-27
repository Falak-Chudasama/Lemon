"""
Lemon FastAPI Application Entrypoint.
In SYNC_ONLY_MODE (default), Lemon operates purely as the MongoDB-backed sync & backup
server for the Android client (via Tailscale), with ZERO desktop/Windows DNS, collector,
or blackout side effects.
"""
import atexit
from contextlib import asynccontextmanager
import logging
import sys
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from app.core.config import settings
from app.core.mongo import mongo_manager
from app.routes.sync import router as sync_router

logger = logging.getLogger("lemon")
logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(name)s: %(message)s")

DESKTOP_ENFORCEMENT = bool(settings.ENABLE_DESKTOP_ENFORCEMENT and not settings.SYNC_ONLY_MODE)

if DESKTOP_ENFORCEMENT:
    from app.services.dns_windows import emergency_reset_sync
    atexit.register(emergency_reset_sync)

    if sys.platform == "win32":
        try:
            import win32api

            def _console_ctrl_handler(ctrl_type):
                logger.warning(f"Windows console control signal {ctrl_type} received. Reverting physical adapter DNS...")
                emergency_reset_sync()
                return False

            win32api.SetConsoleCtrlHandler(_console_ctrl_handler, True)
        except Exception as e:
            logger.debug(f"Could not register Win32 console control handler: {e}")


@asynccontextmanager
async def lifespan(app: FastAPI):
    if not DESKTOP_ENFORCEMENT:
        logger.info("Starting Lemon Server in PASSIVE SYNC-ONLY mode (MongoDB Basket Suite). Desktop enforcement disabled.")
        mongo_manager.connect()
        await mongo_manager.init_indexes()
        yield
        logger.info("Shutting down Lemon Sync Server...")
        mongo_manager.close()
        logger.info("Lemon shutdown complete.")
        return

    # Legacy desktop enforcement path (disabled by default)
    from app.core.database import init_db
    from app.services.dns_engine import policy_engine
    from app.services.dns_server import dns_server
    from app.services.dns_windows import emergency_reset_sync, windows_dns_enforcer
    from app.services.quarantine_manager import quarantine_manager
    from app.services.activity_service import activity_engine

    logger.info("Initializing Lemon Desktop engine...")
    await init_db()
    mongo_manager.connect()
    await mongo_manager.init_indexes()

    try:
        policy_engine.load_feeds_from_disk()
    except Exception as e:
        logger.error(f"Error loading DNS feeds: {e}")

    try:
        await policy_engine.load_from_db()
    except Exception as e:
        logger.error(f"Error loading rules and settings from DB: {e}")

    await quarantine_manager.reload_from_db()

    try:
        await dns_server.start()
    except Exception as e:
        dns_server.is_running = False
        logger.error(f"Could not bind authoritative DNS on port {settings.DNS_PORT}: {e}.")

    try:
        from app.routes.dns import restore_dns_state_on_startup
        await restore_dns_state_on_startup()
    except Exception as e:
        logger.error(f"Error restoring DNS state on startup: {e}")

    collector_proc = None
    if getattr(settings, "ENABLE_PYTHON_COLLECTOR", False):
        try:
            from pathlib import Path
            import subprocess
            collector_script = Path(__file__).resolve().parent.parent.parent / "collector" / "collector.py"
            if collector_script.exists():
                flags = subprocess.CREATE_NO_WINDOW if sys.platform == "win32" else 0
                collector_proc = subprocess.Popen(
                    [sys.executable, str(collector_script)],
                    creationflags=flags
                )
        except Exception as exc:
            logger.warning(f"Could not start background activity collector: {exc}")

    yield

    if collector_proc:
        try:
            collector_proc.terminate()
        except Exception:
            pass
    try:
        await activity_engine.flush()
    except Exception:
        pass
    try:
        windows_dns_enforcer.stop_watchdog()
    except Exception:
        pass
    try:
        await dns_server.stop()
    except Exception:
        pass
    try:
        emergency_reset_sync()
    except Exception:
        pass
    mongo_manager.close()


app = FastAPI(
    title="Lemon Sync Server API",
    description="Passive MongoDB-backed sync & configuration store for the Lemon Android client (Tailscale-only). Desktop enforcement is disabled.",
    version="2.2.0",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.CORS_ORIGINS,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Primary Android sync routes (Cherry contract)
app.include_router(sync_router)

if DESKTOP_ENFORCEMENT:
    from app.routes.system import router as system_router
    from app.routes.dns import router as dns_router
    from app.routes.activity import router as activity_router
    from app.routes.quarantine import router as quarantine_router
    from app.routes.settings import router as settings_router
    from app.routes.websocket import router as ws_router

    app.include_router(system_router)
    app.include_router(dns_router)
    app.include_router(activity_router)
    app.include_router(quarantine_router)
    app.include_router(settings_router)
    app.include_router(ws_router)
else:
    @app.get("/api/v1/system/health")
    async def legacy_health_shim():
        mongo_ok = await mongo_manager.is_healthy()
        return {
            "status": "healthy" if mongo_ok else "degraded",
            "service": "lemon-sync-server",
            "mode": "sync_only",
            "desktop_enforcement": False,
            "database_ok": mongo_ok,
            "dns_service_ok": False,
            "blackout_active": False,
            "strict_mode_active": False,
        }


@app.get("/")
async def root():
    return {
        "service": "lemon",
        "version": "2.2.0",
        "status": "online",
        "mode": "sync_only" if not DESKTOP_ENFORCEMENT else "desktop",
        "desktop_enforcement": DESKTOP_ENFORCEMENT,
        "webapp": "retired",
        "sync_endpoint": "/api/sync",
        "health_endpoint": "/api/system/health",
        "docs_url": "/docs",
    }
