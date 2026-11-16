"""
Lemon Desktop FastAPI Application Entrypoint.
Orchestrates lifespan startup, CORS configuration, SQLite database initialization,
feed ingestion, DNS resolver initialization, and routing.
"""
from contextlib import asynccontextmanager
import logging
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from app.core.config import settings
from app.core.database import init_db
from app.services.dns_engine import policy_engine
from app.services.dns_server import dns_server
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

    # 2. Ingest DNS threat feeds and blocklists
    try:
        policy_engine.load_feeds_from_disk()
    except Exception as e:
        logger.error(f"Error loading DNS feeds: {e}")

    # 3. Reload active Quarantines
    await quarantine_manager.reload_from_db()

    # 4. Start authoritative DNS Resolver
    try:
        await dns_server.start()
    except Exception as e:
        logger.warning(f"Could not bind default DNS port {settings.DNS_PORT}: {e}")
        # Fallback to test port if unprivileged
        dns_server.set_port(settings.DNS_TEST_PORT)
        try:
            await dns_server.start()
        except Exception as e2:
            logger.error(f"Could not start DNS server on fallback port {settings.DNS_TEST_PORT}: {e2}")

    # 5. Start background desktop activity collector
    collector_proc = None
    try:
        from pathlib import Path
        import subprocess
        import sys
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

    yield

    logger.info("Shutting down Lemon Desktop engine...")
    if collector_proc:
        try:
            collector_proc.terminate()
        except Exception:
            pass
    # Flush active activity sessions
    await activity_engine.flush()
    # Stop DNS server
    await dns_server.stop()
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
    }

        "docs_url": "/docs"
    }
