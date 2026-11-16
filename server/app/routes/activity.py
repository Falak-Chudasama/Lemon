"""
Lemon Activity Intelligence API Endpoints.
Provides high-throughput event ingestion, keyset-paginated historical event retrieval,
session streams with completion reasons, timezone-aware date summaries, and collector heartbeats.
"""
import json
import zoneinfo
from datetime import datetime, date, timezone
from typing import List, Optional, Union
from fastapi import APIRouter, Depends, HTTPException, Query
from fastapi.responses import FileResponse
from app.services.icon_service import WindowsIconService
from sqlalchemy import select, desc, asc, and_, or_
from sqlalchemy.ext.asyncio import AsyncSession
from app.core.database import get_db
from app.core.security import time_authority
from app.core.pagination import encode_cursor, decode_cursor
from app.models.db_models import ActivitySessionModel, RawEventModel
from app.models.schema import (
    IngestEventRequest, BrowserEventRequest, IngestBatchResponse,
    ActivitySummaryResponse, ActivitySessionDTO, ActivitySessionsPageResponse,
    RawEventDTO, ActivityEventsPageResponse,
    CollectorHeartbeatRequest, CollectorHeartbeatResponse
)
from app.services.activity_service import activity_engine
from app.services.analytics_service import analytics_service
from app.services.collector_tracker import collector_tracker

router = APIRouter(prefix="/api/v1/activity", tags=["Activity Intelligence"])

def validate_timezone(tz_name: Optional[str]) -> str:
    """Validates IANA timezone name. Returns valid timezone or raises HTTP 400."""
    if not tz_name:
        return "UTC"
    try:
        zoneinfo.ZoneInfo(tz_name)
        return tz_name
    except Exception:
        raise HTTPException(
            status_code=400,
            detail=f"Invalid IANA timezone identifier: '{tz_name}'. Expected e.g. 'Asia/Kolkata', 'UTC', 'America/New_York'"
        )

# ----------------------------------------------------
# EVENT INGESTION & COLLECTOR HEARTBEAT
# ----------------------------------------------------
@router.post("/ingest", response_model=IngestBatchResponse)
async def ingest_native_event(req: Union[IngestEventRequest, List[IngestEventRequest]]):
    events = req if isinstance(req, list) else [req]
    for ev in events:
        await activity_engine.ingest_event(
            event_type=ev.event_type,
            timestamp_utc=ev.timestamp_utc,
            app_name=ev.app_name,
            process_name=ev.process_name,
            window_title=ev.window_title,
            url=ev.url,
            tab_title=ev.tab_title,
            virtual_desktop=ev.virtual_desktop,
            device_id=ev.device_id,
            platform=ev.platform,
            collector=ev.collector,
            raw_payload=ev.raw_payload
        )
    return IngestBatchResponse(success=True, processed_count=len(events), message=f"{len(events)} event(s) processed")

@router.post("/browser-event", response_model=IngestBatchResponse)
async def ingest_browser_event(req: BrowserEventRequest):
    ts = req.timestamp_utc or time_authority.now()
    event_type = "TAB_ACTIVATE" if req.is_active else "TAB_DEACTIVATE"

    await activity_engine.ingest_event(
        event_type=event_type,
        timestamp_utc=ts,
        app_name=req.browser_name,
        process_name=f"{req.browser_name.lower()}.exe",
        window_title=f"{req.tab_title} - {req.browser_name}",
        url=req.url,
        tab_title=req.tab_title,
        virtual_desktop="Desktop 1",
        collector="chromium-extension",
        raw_payload={"window_id": req.window_id, "tab_id": req.tab_id}
    )
    return IngestBatchResponse(success=True, processed_count=1, message="Browser event processed")

@router.post("/heartbeat", response_model=CollectorHeartbeatResponse)
async def record_collector_heartbeat(req: CollectorHeartbeatRequest):
    collector_tracker.record_heartbeat(
        collector_id=req.collector,
        collector_type=req.collector_type,
        version=req.version,
        last_error=req.last_error,
        metrics=req.metrics
    )
    return CollectorHeartbeatResponse(
        success=True,
        collector=req.collector,
        status="HEALTHY",
        server_time_utc=time_authority.now()
    )

# ----------------------------------------------------
# HISTORICAL ACTIVITY EVENTS (KEYSET CURSOR PAGINATED)
# ----------------------------------------------------
@router.get("/events", response_model=ActivityEventsPageResponse)
async def get_historical_activity_events(
    start_utc: Optional[float] = Query(None, description="Inclusive beginning of requested interval (Unix timestamp)"),
    end_utc: Optional[float] = Query(None, description="Exclusive end of requested interval (Unix timestamp)"),
    event_type: Optional[str] = Query(None, description="Optional event-type filter (e.g. APP_FOREGROUND)"),
    collector: Optional[str] = Query(None, description="Optional collector filter (e.g. native-csharp)"),
    limit: int = Query(100, ge=1, le=1000, description="Maximum returned records per page"),
    cursor: Optional[str] = Query(None, description="Opaque keyset cursor for forward pagination"),
    db: AsyncSession = Depends(get_db)
):
    """
    Retrieves detailed, chronologically ordered raw activity events for an arbitrary historical interval.
    Uses stable keyset pagination (timestamp_utc, id) to eliminate duplicate or missing records.
    """
    actual_start = start_utc if start_utc is not None else 0.0
    actual_end = end_utc if end_utc is not None else (time_authority.now() + 86400.0)

    if actual_start >= actual_end:
        raise HTTPException(
            status_code=400,
            detail=f"Invalid time interval: start_utc ({actual_start}) must be strictly less than end_utc ({actual_end})"
        )

    # Decode cursor if provided
    cursor_tuple = None
    if cursor:
        try:
            cursor_tuple = decode_cursor(cursor)
        except ValueError as err:
            raise HTTPException(status_code=400, detail=str(err))

    # Construct bounded query
    conditions = [
        RawEventModel.timestamp_utc >= actual_start,
        RawEventModel.timestamp_utc < actual_end
    ]

    if event_type:
        conditions.append(RawEventModel.event_type == event_type.strip())
    if collector:
        conditions.append(RawEventModel.collector == collector.strip())

    if cursor_tuple:
        c_ts, c_id = cursor_tuple
        c_id_int = int(c_id) if str(c_id).isdigit() else 0
        conditions.append(
            or_(
                RawEventModel.timestamp_utc > c_ts,
                and_(
                    RawEventModel.timestamp_utc == c_ts,
                    RawEventModel.id > c_id_int
                )
            )
        )

    stmt = select(RawEventModel).where(and_(*conditions)).order_by(
        asc(RawEventModel.timestamp_utc),
        asc(RawEventModel.id)
    ).limit(limit + 1)

    result = await db.execute(stmt)
    rows = result.scalars().all()

    has_more = len(rows) > limit
    page_rows = rows[:limit]

    next_cursor = None
    if has_more and page_rows:
        last_item = page_rows[-1]
        next_cursor = encode_cursor(last_item.timestamp_utc, last_item.id)

    dt_start = datetime.fromtimestamp(actual_start, tz=timezone.utc)
    dt_end = datetime.fromtimestamp(actual_end, tz=timezone.utc)

    items = []
    for r in page_rows:
        raw_dict = json.loads(r.raw_payload) if r.raw_payload else None
        iso_str = datetime.fromtimestamp(r.timestamp_utc, tz=timezone.utc).isoformat()
        items.append(RawEventDTO(
            id=r.id,
            device_id=r.device_id,
            platform=r.platform,
            collector=r.collector,
            event_type=r.event_type,
            timestamp_utc=r.timestamp_utc,
            timestamp_iso=iso_str,
            app_name=r.app_name,
            process_name=r.process_name,
            window_title=r.window_title,
            url=r.url,
            normalized_url=r.url,
            domain=None,
            tab_title=r.tab_title,
            virtual_desktop=r.virtual_desktop,
            raw_payload=raw_dict
        ))

    return ActivityEventsPageResponse(
        items=items,
        next_cursor=next_cursor,
        has_more=has_more,
        total_returned=len(items),
        start_utc=actual_start,
        end_utc=actual_end,
        period_start_iso=dt_start.isoformat(),
        period_end_iso=dt_end.isoformat()
    )

# ----------------------------------------------------
# HISTORICAL ACTIVITY SESSIONS
# ----------------------------------------------------
@router.get("/sessions", response_model=Union[ActivitySessionsPageResponse, List[ActivitySessionDTO]])
async def get_activity_sessions(
    start_utc: Optional[float] = Query(None, description="Inclusive start UTC timestamp"),
    end_utc: Optional[float] = Query(None, description="Exclusive end UTC timestamp"),
    app_name: Optional[str] = Query(None, description="Filter by application name"),
    collector: Optional[str] = Query(None, description="Filter by collector"),
    category: Optional[str] = Query(None, description="Filter by category (Development, Work, Browsing, etc.)"),
    limit: int = Query(50, ge=1, le=500, description="Maximum returned sessions"),
    cursor: Optional[str] = Query(None, description="Keyset pagination cursor"),
    offset: Optional[int] = Query(None, ge=0, description="Legacy offset pagination"),
    order: Optional[str] = Query(None, description="Sort order: 'asc' (chronological) or 'desc' (most recent first)"),
    db: AsyncSession = Depends(get_db)
):
    """
    Retrieves reconstructed activity sessions. Supports keyset pagination when start_utc
    or cursor is supplied; maintains backward compatibility with legacy offset requests.
    """
    if start_utc is not None and end_utc is not None and start_utc >= end_utc:
        raise HTTPException(
            status_code=400,
            detail=f"Invalid time interval: start_utc ({start_utc}) must be strictly less than end_utc ({end_utc})"
        )

    # Determine sort direction: default to 'desc' for legacy offset, 'asc' for interval / cursor streams
    is_legacy_offset = (offset is not None and cursor is None)
    sort_dir = order.lower() if order else ("desc" if is_legacy_offset else "asc")

    cursor_tuple = None
    if cursor:
        try:
            cursor_tuple = decode_cursor(cursor)
        except ValueError as err:
            raise HTTPException(status_code=400, detail=str(err))

    conditions = []
    if start_utc is not None:
        conditions.append(ActivitySessionModel.start_utc >= start_utc)
    if end_utc is not None:
        conditions.append(ActivitySessionModel.start_utc < end_utc)
    if app_name:
        conditions.append(ActivitySessionModel.app_name.ilike(f"%{app_name.strip()}%"))
    if collector:
        conditions.append(ActivitySessionModel.collector == collector.strip())
    if category:
        conditions.append(ActivitySessionModel.category == category.strip())

    if cursor_tuple:
        c_ts, c_id = cursor_tuple
        if sort_dir == "asc":
            conditions.append(
                or_(
                    ActivitySessionModel.start_utc > c_ts,
                    and_(
                        ActivitySessionModel.start_utc == c_ts,
                        ActivitySessionModel.id > str(c_id)
                    )
                )
            )
        else:
            conditions.append(
                or_(
                    ActivitySessionModel.start_utc < c_ts,
                    and_(
                        ActivitySessionModel.start_utc == c_ts,
                        ActivitySessionModel.id < str(c_id)
                    )
                )
            )

    if sort_dir == "asc":
        order_clause = [asc(ActivitySessionModel.start_utc), asc(ActivitySessionModel.id)]
    else:
        order_clause = [desc(ActivitySessionModel.start_utc), desc(ActivitySessionModel.id)]

    stmt = select(ActivitySessionModel)
    if conditions:
        stmt = stmt.where(and_(*conditions))
    stmt = stmt.order_by(*order_clause)

    if is_legacy_offset:
        stmt = stmt.offset(offset).limit(limit)
        res = await db.execute(stmt)
        records = res.scalars().all()
        return [
            ActivitySessionDTO(
                id=r.id,
                device_id=r.device_id,
                platform=r.platform,
                collector=r.collector,
                app_name=r.app_name,
                process_name=r.process_name,
                window_title=r.window_title,
                browser_name=r.browser_name,
                domain=r.domain,
                normalized_url=r.normalized_url,
                tab_title=r.tab_title,
                start_utc=r.start_utc,
                end_utc=r.end_utc,
                duration_seconds=r.duration_seconds,
                active_seconds=r.active_seconds,
                passive_seconds=r.passive_seconds,
                idle_seconds=r.idle_seconds,
                virtual_desktop=r.virtual_desktop,
                category=r.category,
                is_closed=r.is_closed,
                termination_reason=r.termination_reason or "NORMAL_TRANSITION",
                start_iso=datetime.fromtimestamp(r.start_utc, tz=timezone.utc).isoformat(),
                end_iso=datetime.fromtimestamp(r.end_utc, tz=timezone.utc).isoformat()
            )
            for r in records
        ]

    # Keyset Paginated Execution
    stmt = stmt.limit(limit + 1)
    res = await db.execute(stmt)
    records = res.scalars().all()

    has_more = len(records) > limit
    page_records = records[:limit]

    next_cursor = None
    if has_more and page_records:
        last = page_records[-1]
        next_cursor = encode_cursor(last.start_utc, last.id)

    items = [
        ActivitySessionDTO(
            id=r.id,
            device_id=r.device_id,
            platform=r.platform,
            collector=r.collector,
            app_name=r.app_name,
            process_name=r.process_name,
            window_title=r.window_title,
            browser_name=r.browser_name,
            domain=r.domain,
            normalized_url=r.normalized_url,
            tab_title=r.tab_title,
            start_utc=r.start_utc,
            end_utc=r.end_utc,
            duration_seconds=r.duration_seconds,
            active_seconds=r.active_seconds,
            passive_seconds=r.passive_seconds,
            idle_seconds=r.idle_seconds,
            virtual_desktop=r.virtual_desktop,
            category=r.category,
            is_closed=r.is_closed,
            termination_reason=r.termination_reason or "NORMAL_TRANSITION",
            start_iso=datetime.fromtimestamp(r.start_utc, tz=timezone.utc).isoformat(),
            end_iso=datetime.fromtimestamp(r.end_utc, tz=timezone.utc).isoformat()
        )
        for r in page_records
    ]

    return ActivitySessionsPageResponse(
        items=items,
        next_cursor=next_cursor,
        has_more=has_more,
        total_returned=len(items),
        start_utc=start_utc,
        end_utc=end_utc
    )

# ----------------------------------------------------
# AGGREGATED REPORTING (WITH HONEST COVERAGE & TIMEZONES)
# ----------------------------------------------------
@router.get("/today", response_model=ActivitySummaryResponse)
async def get_today_summary(
    timezone: Optional[str] = Query(None, description="IANA timezone (e.g. Asia/Kolkata)")
):
    tz = validate_timezone(timezone)
    return await analytics_service.get_today(tz)

@router.get("/yesterday", response_model=ActivitySummaryResponse)
async def get_yesterday_summary(
    timezone: Optional[str] = Query(None, description="IANA timezone (e.g. Asia/Kolkata)")
):
    tz = validate_timezone(timezone)
    return await analytics_service.get_yesterday(tz)

@router.get("/week", response_model=ActivitySummaryResponse)
async def get_week_summary(
    timezone: Optional[str] = Query(None, description="IANA timezone (e.g. Asia/Kolkata)")
):
    tz = validate_timezone(timezone)
    return await analytics_service.get_this_week(tz)

@router.get("/month", response_model=ActivitySummaryResponse)
async def get_month_summary(
    timezone: Optional[str] = Query(None, description="IANA timezone (e.g. Asia/Kolkata)")
):
    tz = validate_timezone(timezone)
    return await analytics_service.get_this_month(tz)

@router.get("/date/{target_date}", response_model=ActivitySummaryResponse)
async def get_date_summary(
    target_date: str,
    timezone: Optional[str] = Query(None, description="IANA timezone (e.g. Asia/Kolkata, America/New_York)")
):
    """
    Returns complete multi-dimensional activity telemetry and honest coverage metadata
    for a specific calendar date evaluated in the requested IANA timezone.
    """
    tz = validate_timezone(timezone)
    try:
        parsed = date.fromisoformat(target_date)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid date format. Expected YYYY-MM-DD")

    return await analytics_service.get_day_summary(parsed, tz)

@router.get("/range", response_model=ActivitySummaryResponse)
async def get_range_summary(
    start_utc: Optional[float] = Query(None, description="Explicit start UTC timestamp"),
    end_utc: Optional[float] = Query(None, description="Explicit end UTC timestamp"),
    start_date: Optional[str] = Query(None, description="Start date YYYY-MM-DD"),
    end_date: Optional[str] = Query(None, description="End date YYYY-MM-DD"),
    timezone: Optional[str] = Query(None, description="IANA timezone for date boundaries")
):
    """
    Returns aggregated activity and coverage for an arbitrary interval, specified either
    via explicit UTC timestamps or calendar dates.
    """
    tz = validate_timezone(timezone)

    if start_utc is not None and end_utc is not None:
        if start_utc >= end_utc:
            raise HTTPException(status_code=400, detail="start_utc must be strictly less than end_utc")
        return await analytics_service.get_summary_for_range(
            start_utc=start_utc,
            end_utc=end_utc,
            date_label=f"utc_{start_utc}_to_{end_utc}",
            timezone_str=tz
        )

    if not start_date or not end_date:
        raise HTTPException(
            status_code=400,
            detail="Must provide either (start_utc, end_utc) or (start_date, end_date)"
        )

    try:
        s_date = date.fromisoformat(start_date)
        e_date = date.fromisoformat(end_date)
        if s_date > e_date:
            raise HTTPException(status_code=400, detail="start_date must be on or before end_date")

        target_tz = zoneinfo.ZoneInfo(tz)
        dt_start = datetime.combine(s_date, datetime.min.time(), tzinfo=target_tz)
        dt_end = datetime.combine(e_date + date.resolution, datetime.min.time(), tzinfo=target_tz)

        return await analytics_service.get_summary_for_range(
            start_utc=dt_start.astimezone(datetime.fromtimestamp(0, tz=timezone.utc).tzinfo).timestamp(),
            end_utc=dt_end.astimezone(datetime.fromtimestamp(0, tz=timezone.utc).tzinfo).timestamp(),
            date_label=f"{start_date}_to_{end_date}",
            timezone_str=tz
        )
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"Invalid date range parameters: {e}")

# ----------------------------------------------------
# COMPACT DIMENSIONAL DRILLDOWNS & ICONS
# ----------------------------------------------------
@router.get("/icon/{app_name:path}")
async def get_app_icon(app_name: str):
    """
    Dynamically serves or extracts the Windows application icon for the specified desktop app or process.
    """
    import asyncio
    clean_name = app_name.strip()
    icon_path = await asyncio.to_thread(WindowsIconService.get_or_extract_icon, clean_name)
    if icon_path and os.path.exists(icon_path):
        return FileResponse(
            icon_path,
            media_type="image/png",
            headers={"Cache-Control": "public, max-age=86400"}
        )
    raise HTTPException(status_code=404, detail=f"Icon not found for {app_name}")

@router.get("/applications")
async def get_application_analytics():
    summary = await analytics_service.get_today()
    apps_with_icons = []
    for app in summary.top_apps:
        app_dict = dict(app) if not isinstance(app, dict) else dict(app)
        app_name = app_dict.get("app_name", "")
        app_dict["icon_url"] = f"/api/v1/activity/icon/{app_name}"
        apps_with_icons.append(app_dict)
    return {
        "date": summary.date_str,
        "applications": apps_with_icons,
        "total_active_seconds": summary.total_active_seconds
    }

@router.get("/websites")
async def get_website_analytics():
    summary = await analytics_service.get_today()
    return {
        "date": summary.date_str,
        "domains": summary.top_domains,
        "normalized_routes": summary.top_routes
    }

@router.get("/browser")
async def get_browser_analytics(
    timezone_str: str = Query("UTC", alias="timezone"),
    db: AsyncSession = Depends(get_db)
):
    """
    Returns aggregated browser activity with site names, domains, common tabs,
    and links, matching the exact format of the Applications tab.
    """
    import zoneinfo
    from datetime import datetime, timezone, timedelta

    tz_name = timezone_str or "UTC"
    try:
        target_tz = zoneinfo.ZoneInfo(tz_name)
    except Exception:
        target_tz = timezone.utc
        tz_name = "UTC"

    now_date = datetime.now(target_tz).date()
    dt_local_start = datetime.combine(now_date, datetime.min.time(), tzinfo=target_tz)
    dt_local_end = dt_local_start + timedelta(days=1)
    start_utc = dt_local_start.astimezone(timezone.utc).timestamp()
    end_utc = dt_local_end.astimezone(timezone.utc).timestamp()

    stmt = select(ActivitySessionModel).where(
        and_(
            ActivitySessionModel.start_utc >= start_utc,
            ActivitySessionModel.start_utc < end_utc
        )
    )
    res = await db.execute(stmt)
    sessions = res.scalars().all()

    import re
    sites: Dict[str, Dict[str, Any]] = {}
    total_browser_secs = 0.0

    browser_app_names = {"google chrome", "chrome.exe", "msedge.exe", "microsoft edge", "firefox.exe", "brave.exe", "arc.exe", "opera.exe"}

    for s in sessions:
        app_lower = (s.app_name or "").lower()
        proc_lower = (s.process_name or "").lower()
        is_browser = app_lower in browser_app_names or proc_lower in browser_app_names or s.domain is not None

        if not is_browser:
            continue

        act_secs = s.active_seconds if s.active_seconds and s.active_seconds > 0 else (s.duration_seconds or 0.0)
        if act_secs <= 0:
            continue
        total_browser_secs += act_secs

        clean_title = (s.tab_title or s.window_title or "Browser").strip()
        site_name = clean_title
        dom = s.domain or ""

        # Clean browser name suffixes
        clean_title = re.sub(r"\s*-\s*(Google Chrome|Microsoft Edge|Brave|Firefox|Opera)\s*$", "", clean_title, flags=re.I).strip()

        if "lemon" in clean_title.lower() or (dom and "lemon" in dom.lower()):
            site_name = "Lemon"
            dom = dom or "lemon.jam"
            cat = "Development"
        elif "cherry" in clean_title.lower() or (dom and "cherry" in dom.lower()):
            site_name = "Cherry"
            dom = dom or "cherry.jam"
            cat = "Work"
        elif "youtube" in clean_title.lower() or (dom and "youtube" in dom.lower()):
            site_name = "YouTube Music" if "music" in clean_title.lower() else "YouTube"
            dom = dom or ("music.youtube.com" if "music" in clean_title.lower() else "youtube.com")
            cat = "Entertainment"
        elif "claude" in clean_title.lower() or (dom and "claude" in dom.lower()):
            site_name = "Claude"
            dom = dom or "claude.ai"
            cat = "Development"
        elif "classroom" in clean_title.lower() or (dom and "classroom" in dom.lower()):
            site_name = "Google Classroom"
            dom = dom or "classroom.google.com"
            cat = "Education"
        elif "google fonts" in clean_title.lower() or (dom and "fonts.google" in dom.lower()):
            site_name = "Google Fonts"
            dom = dom or "fonts.google.com"
            cat = "Development"
        elif "google search" in clean_title.lower() or "google.com" in dom:
            site_name = "Google Search"
            dom = dom or "google.com"
            cat = "Browsing"
        elif "basket" in clean_title.lower():
            site_name = "Basket"
            dom = dom or "basket.local"
            cat = "Development"
        else:
            parts = clean_title.split(" - ")
            site_name = parts[-1] if len(parts) > 1 and len(parts[-1]) < 25 else (parts[0][:30] or "Web")
            dom = dom or (f"{site_name.lower().replace(' ', '')}.com")
            cat = "Browsing"

        key = site_name.lower()
        if key not in sites:
            sites[key] = {
                "site_name": site_name,
                "domain": dom,
                "duration_seconds": 0.0,
                "sessions": 0,
                "common_tabs": [],
                "common_links": [],
                "category": cat
            }

        sites[key]["duration_seconds"] += act_secs
        sites[key]["sessions"] += 1
        if clean_title and clean_title not in sites[key]["common_tabs"] and len(sites[key]["common_tabs"]) < 3:
            sites[key]["common_tabs"].append(clean_title)
        link = s.normalized_url or dom
        if link and link not in sites[key]["common_links"] and len(sites[key]["common_links"]) < 3:
            sites[key]["common_links"].append(link)

    sorted_sites = sorted(sites.values(), key=lambda x: x["duration_seconds"], reverse=True)
    for s in sorted_sites:
        s["percentage"] = round((s["duration_seconds"] / total_browser_secs) * 100, 1) if total_browser_secs > 0 else 0

    return {
        "total_browser_seconds": round(total_browser_secs, 1),
        "sites": sorted_sites
    }

@router.get("/youtube")
async def get_youtube_analytics():
    summary = await analytics_service.get_today()
    return summary.youtube_stats

@router.get("/virtual-desktops")
async def get_virtual_desktop_analytics():
    summary = await analytics_service.get_today()
    return {
        "date": summary.date_str,
        "desktops": summary.virtual_desktops
    }
