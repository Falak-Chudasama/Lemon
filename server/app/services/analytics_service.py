"""
Lemon Analytics and Aggregation Engine.
Efficient date-range aggregations, top application stats, YouTube intelligence,
context switch metrics, and honest activity coverage reporting for Cherry.
"""
import zoneinfo
from datetime import datetime, date, timedelta, timezone
from typing import Dict, Any, List, Optional
from sqlalchemy import select, func, and_
from app.core.database import AsyncSessionFactory
from app.core.security import time_authority
from app.models.db_models import ActivitySessionModel, RawEventModel
from app.models.schema import ActivitySummaryResponse, ActivityCoverageInfo
from app.services.collector_tracker import collector_tracker

class AnalyticsService:
    async def compute_coverage(
        self,
        start_utc: float,
        end_utc: float,
        timezone_str: str,
        sessions: List[ActivitySessionModel]
    ) -> ActivityCoverageInfo:
        """
        Calculates honest coverage, gaps, collector availability, and retention status
        for a given UTC interval so Cherry never confuses inactivity with missing telemetry.
        """
        now = time_authority.now()
        dt_start = datetime.fromtimestamp(start_utc, tz=timezone.utc)
        dt_end = datetime.fromtimestamp(end_utc, tz=timezone.utc)

        interval_meta = {
            "start_utc": round(start_utc, 3),
            "end_utc": round(end_utc, 3),
            "timezone": timezone_str,
            "start_iso": dt_start.isoformat(),
            "end_iso": dt_end.isoformat(),
            "duration_seconds": round(end_utc - start_utc, 1)
        }

        # Check earliest record in database to determine retention boundary
        async with AsyncSessionFactory() as session:
            earliest_stmt = select(func.min(RawEventModel.timestamp_utc))
            earliest_res = await session.execute(earliest_stmt)
            earliest_db_ts = earliest_res.scalar()

            # Also query distinct collectors active during this interval
            coll_stmt = select(RawEventModel.collector).where(
                and_(
                    RawEventModel.timestamp_utc >= start_utc,
                    RawEventModel.timestamp_utc < end_utc
                )
            ).distinct()
            coll_res = await session.execute(coll_stmt)
            collectors_in_range = [r[0] for r in coll_res.fetchall()]

        # Retention evaluation
        retention_status = "AVAILABLE"
        if start_utc > now:
            retention_status = "NOT_YET_COLLECTED"
        elif earliest_db_ts is not None:
            if end_utc <= earliest_db_ts:
                retention_status = "EXPIRED"
            elif start_utc < earliest_db_ts < end_utc:
                retention_status = "PARTIAL"

        # Observed boundary calculations
        first_obs_utc: Optional[float] = None
        last_obs_utc: Optional[float] = None
        total_active_secs = 0.0
        total_idle_secs = 0.0
        gaps: List[Dict[str, Any]] = []

        if sessions:
            first_obs_utc = min(s.start_utc for s in sessions)
            last_obs_utc = max(s.end_utc for s in sessions)
            total_active_secs = sum(s.active_seconds for s in sessions)
            total_idle_secs = sum(s.idle_seconds for s in sessions)

            # Sort sessions to detect telemetry gaps > 300 seconds (5 min)
            sorted_sessions = sorted(sessions, key=lambda x: x.start_utc)
            for i in range(len(sorted_sessions) - 1):
                prev_end = sorted_sessions[i].end_utc
                next_start = sorted_sessions[i + 1].start_utc
                gap_dur = next_start - prev_end
                if gap_dur >= 300.0:  # 5 minutes threshold
                    gaps.append({
                        "gap_start_utc": round(prev_end, 3),
                        "gap_end_utc": round(next_start, 3),
                        "gap_duration_seconds": round(gap_dur, 1),
                        "gap_type": "TELEMETRY_GAP",
                        "start_utc": round(prev_end, 3),
                        "end_utc": round(next_start, 3),
                        "duration_seconds": round(gap_dur, 1),
                        "start_iso": datetime.fromtimestamp(prev_end, tz=timezone.utc).isoformat(),
                        "end_iso": datetime.fromtimestamp(next_start, tz=timezone.utc).isoformat(),
                        "reason": "NO_ACTIVITY_LOGGED"
                    })

        observed_span = max(0.0, (last_obs_utc - first_obs_utc)) if (first_obs_utc and last_obs_utc) else 0.0
        total_gap_secs = sum(g["duration_seconds"] for g in gaps)

        expected_span = max(0.0, end_utc - start_utc)
        total_observed = sum(s.duration_seconds for s in sessions) if sessions else 0.0
        coverage_ratio = min(1.0, max(0.0, total_observed / expected_span)) if expected_span > 0 else 0.0

        try:
            target_tz = zoneinfo.ZoneInfo(timezone_str)
        except Exception:
            target_tz = timezone.utc

        dt_start_local = datetime.fromtimestamp(start_utc, tz=target_tz)
        dt_end_local = datetime.fromtimestamp(end_utc, tz=target_tz)

        # Merge active collectors
        all_collectors = list(set(collectors_in_range + [s.collector for s in sessions]))

        # Coverage status determination
        coverage_status = "UNKNOWN"
        if retention_status == "EXPIRED":
            coverage_status = "UNKNOWN"
        elif retention_status == "NOT_YET_COLLECTED":
            coverage_status = "NOT_YET_COLLECTED"
        elif total_active_secs > 0:
            if len(gaps) == 0 and observed_span > 0:
                coverage_status = "COMPLETE"
            else:
                coverage_status = "PARTIAL"
        elif all_collectors:
            # Collectors were active, but user was purely idle
            coverage_status = "COMPLETE"
        else:
            coverage_status = "UNKNOWN"

        first_iso = datetime.fromtimestamp(first_obs_utc, tz=timezone.utc).isoformat() if first_obs_utc else None
        last_iso = datetime.fromtimestamp(last_obs_utc, tz=timezone.utc).isoformat() if last_obs_utc else None

        return ActivityCoverageInfo(
            requested_interval=interval_meta,
            status=coverage_status,
            collectors_available=all_collectors,
            active_collectors=all_collectors,
            timezone=timezone_str,
            period_start_utc=round(start_utc, 3),
            period_end_utc=round(end_utc, 3),
            period_start_iso=dt_start_local.isoformat(),
            period_end_iso=dt_end_local.isoformat(),
            expected_span_seconds=round(expected_span, 1),
            total_observed_seconds=round(total_observed, 1),
            coverage_ratio=round(coverage_ratio, 4),
            first_observed_utc=first_obs_utc,
            last_observed_utc=last_obs_utc,
            first_observed_iso=first_iso,
            last_observed_iso=last_iso,
            observed_span_seconds=round(observed_span, 1),
            total_active_seconds=round(total_active_secs, 1),
            total_idle_seconds=round(total_idle_secs, 1),
            gap_count=len(gaps),
            total_gap_seconds=round(total_gap_secs, 1),
            gaps=gaps,
            retention_status=retention_status
        )

    async def get_summary_for_range(
        self,
        start_utc: float,
        end_utc: float,
        date_label: str = "custom",
        timezone_str: str = "UTC"
    ) -> ActivitySummaryResponse:
        async with AsyncSessionFactory() as session:
            stmt = select(ActivitySessionModel).where(
                and_(
                    ActivitySessionModel.start_utc >= start_utc,
                    ActivitySessionModel.start_utc < end_utc
                )
            )
            result = await session.execute(stmt)
            sessions = list(result.scalars().all())

        # Include live in-flight active session if within range
        from app.services.activity_service import activity_engine
        active_snap = activity_engine.get_active_session_snapshot()
        if active_snap and (start_utc <= active_snap.start_utc < end_utc):
            sessions.append(active_snap)

        total_active = 0.0
        total_passive = 0.0
        total_idle = 0.0
        productive = 0.0
        entertainment = 0.0
        longest_focus = 0.0
        context_switches = max(0, len(sessions) - 1)

        app_map: Dict[str, Dict[str, Any]] = {}
        domain_map: Dict[str, Dict[str, Any]] = {}
        route_map: Dict[str, Dict[str, Any]] = {}
        desktop_map: Dict[str, float] = {}
        hourly_buckets = [0.0] * 24

        youtube_stats = {
            "total_viewing_seconds": 0.0,
            "shorts_seconds": 0.0,
            "standard_video_seconds": 0.0,
            "videos_watched_count": 0,
            "video_titles": []
        }

        for s in sessions:
            dur = s.duration_seconds
            act = s.active_seconds
            pas = s.passive_seconds
            idl = s.idle_seconds

            total_active += act
            total_passive += pas
            total_idle += idl

            if act > longest_focus:
                longest_focus = act

            category = s.category
            if category == "Other" or not category:
                from app.services.activity_service import categorize_activity
                category = categorize_activity(s.app_name or "", s.process_name or "", s.domain)

            if category in ("Development", "Work", "Utilities"):
                productive += act
            elif category in ("Entertainment", "Social"):
                entertainment += act

            # App grouping
            app_key = s.app_name
            if app_key not in app_map:
                app_map[app_key] = {"app_name": app_key, "duration_seconds": 0.0, "category": category, "sessions": 0}
            app_map[app_key]["duration_seconds"] += act
            app_map[app_key]["sessions"] += 1

            # Domain grouping
            if s.domain:
                dom_key = s.domain
                if dom_key not in domain_map:
                    domain_map[dom_key] = {"domain": dom_key, "duration_seconds": 0.0, "category": s.category, "sessions": 0}
                domain_map[dom_key]["duration_seconds"] += act
                domain_map[dom_key]["sessions"] += 1

            # Route grouping
            if s.normalized_url:
                r_key = s.normalized_url
                if r_key not in route_map:
                    route_map[r_key] = {"route": r_key, "domain": s.domain, "title": s.tab_title, "duration_seconds": 0.0}
                route_map[r_key]["duration_seconds"] += act

            # Virtual Desktop grouping
            desk = s.virtual_desktop or "Desktop 1"
            desktop_map[desk] = desktop_map.get(desk, 0.0) + act

            # Hourly distribution in target timezone
            try:
                target_tz = zoneinfo.ZoneInfo(timezone_str)
            except Exception:
                target_tz = timezone.utc
            s_dt = datetime.fromtimestamp(s.start_utc, tz=target_tz)
            hourly_buckets[s_dt.hour] += act

            # YouTube specific tracking
            if s.domain and "youtube.com" in s.domain:
                youtube_stats["total_viewing_seconds"] += act
                youtube_stats["videos_watched_count"] += 1
                if s.normalized_url and "shorts" in s.normalized_url:
                    youtube_stats["shorts_seconds"] += act
                else:
                    youtube_stats["standard_video_seconds"] += act
                if s.tab_title and s.tab_title not in youtube_stats["video_titles"]:
                    youtube_stats["video_titles"].append(s.tab_title)

        top_apps = sorted(app_map.values(), key=lambda x: x["duration_seconds"], reverse=True)[:10]
        top_domains = sorted(domain_map.values(), key=lambda x: x["duration_seconds"], reverse=True)[:10]
        top_routes = sorted(route_map.values(), key=lambda x: x["duration_seconds"], reverse=True)[:10]
        virtual_desktops = [{"desktop": k, "duration_seconds": v} for k, v in desktop_map.items()]
        hourly_distribution = [{"hour": h, "active_seconds": hourly_buckets[h]} for h in range(24)]

        # Calculate coverage info
        coverage = await self.compute_coverage(start_utc, end_utc, timezone_str, sessions)

        try:
            target_tz = zoneinfo.ZoneInfo(timezone_str)
        except Exception:
            target_tz = timezone.utc

        dt_start = datetime.fromtimestamp(start_utc, tz=target_tz)
        dt_end = datetime.fromtimestamp(end_utc, tz=target_tz)

        return ActivitySummaryResponse(
            date_str=date_label,
            timezone=timezone_str,
            period_start_utc=round(start_utc, 3),
            period_end_utc=round(end_utc, 3),
            period_start_iso=dt_start.isoformat(),
            period_end_iso=dt_end.isoformat(),
            total_active_seconds=round(total_active, 1),
            total_passive_seconds=round(total_passive, 1),
            total_idle_seconds=round(total_idle, 1),
            productive_seconds=round(productive, 1),
            entertainment_seconds=round(entertainment, 1),
            context_switches=context_switches,
            longest_focus_seconds=round(longest_focus, 1),
            top_apps=top_apps,
            top_domains=top_domains,
            top_routes=top_routes,
            youtube_stats=youtube_stats,
            virtual_desktops=virtual_desktops,
            hourly_distribution=hourly_distribution,
            coverage=coverage
        )

    async def get_day_summary(self, target_date: date, timezone_str: Optional[str] = None) -> ActivitySummaryResponse:
        tz_name = timezone_str or "UTC"
        try:
            target_tz = zoneinfo.ZoneInfo(tz_name)
        except Exception:
            target_tz = timezone.utc
            tz_name = "UTC"

        # Calculate exact midnight-to-midnight boundary in the target timezone
        dt_local_start = datetime.combine(target_date, datetime.min.time(), tzinfo=target_tz)
        dt_local_end = dt_local_start + timedelta(days=1)

        start_utc = dt_local_start.astimezone(timezone.utc).timestamp()
        end_utc = dt_local_end.astimezone(timezone.utc).timestamp()

        return await self.get_summary_for_range(
            start_utc=start_utc,
            end_utc=end_utc,
            date_label=target_date.isoformat(),
            timezone_str=tz_name
        )

    async def get_today(self, timezone_str: Optional[str] = None) -> ActivitySummaryResponse:
        tz_name = timezone_str or "UTC"
        try:
            target_tz = zoneinfo.ZoneInfo(tz_name)
        except Exception:
            target_tz = timezone.utc
        now_date = datetime.now(target_tz).date()
        return await self.get_day_summary(now_date, tz_name)

    async def get_yesterday(self, timezone_str: Optional[str] = None) -> ActivitySummaryResponse:
        tz_name = timezone_str or "UTC"
        try:
            target_tz = zoneinfo.ZoneInfo(tz_name)
        except Exception:
            target_tz = timezone.utc
        yesterday_date = datetime.now(target_tz).date() - timedelta(days=1)
        return await self.get_day_summary(yesterday_date, tz_name)

    async def get_this_week(self, timezone_str: Optional[str] = None) -> ActivitySummaryResponse:
        tz_name = timezone_str or "UTC"
        try:
            target_tz = zoneinfo.ZoneInfo(tz_name)
        except Exception:
            target_tz = timezone.utc
        today = datetime.now(target_tz).date()
        start_of_week = today - timedelta(days=today.weekday())
        dt_local_start = datetime.combine(start_of_week, datetime.min.time(), tzinfo=target_tz)
        dt_local_end = datetime.combine(today + timedelta(days=1), datetime.min.time(), tzinfo=target_tz)

        return await self.get_summary_for_range(
            start_utc=dt_local_start.astimezone(timezone.utc).timestamp(),
            end_utc=dt_local_end.astimezone(timezone.utc).timestamp(),
            date_label="this_week",
            timezone_str=tz_name
        )

    async def get_this_month(self, timezone_str: Optional[str] = None) -> ActivitySummaryResponse:
        tz_name = timezone_str or "UTC"
        try:
            target_tz = zoneinfo.ZoneInfo(tz_name)
        except Exception:
            target_tz = timezone.utc
        today = datetime.now(target_tz).date()
        start_of_month = today.replace(day=1)
        dt_local_start = datetime.combine(start_of_month, datetime.min.time(), tzinfo=target_tz)
        dt_local_end = datetime.combine(today + timedelta(days=1), datetime.min.time(), tzinfo=target_tz)

        return await self.get_summary_for_range(
            start_utc=dt_local_start.astimezone(timezone.utc).timestamp(),
            end_utc=dt_local_end.astimezone(timezone.utc).timestamp(),
            date_label="this_month",
            timezone_str=tz_name
        )

analytics_service = AnalyticsService()
