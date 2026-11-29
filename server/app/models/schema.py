"""
Lemon Pydantic Schemas for API Requests, Responses, and System Payloads.
Fully typed, validated schemas conforming to Fruit Family standards.
"""
from typing import Optional, List, Dict, Any
from pydantic import BaseModel, Field

# ----------------------------------------------------
# SYSTEM, HEALTH & COLLECTORS
# ----------------------------------------------------
class SystemHealthResponse(BaseModel):
    status: str
    service: str = "lemon-desktop"
    version: str = "1.0.0"
    database_ok: bool
    dns_service_ok: bool
    blackout_active: bool
    strict_mode_active: bool
    timestamp_utc: float

class CollectorHealthDTO(BaseModel):
    collector_id: str
    collector_type: str
    version: str = "1.0.0"
    status: str  # CONNECTED, STALE, DISCONNECTED, IDLE_SUSPENDED
    first_seen_utc: float
    last_seen_utc: float
    last_heartbeat_utc: float
    last_event_utc: Optional[float] = None
    last_event_type: Optional[str] = None
    total_events_ingested: int = 0
    last_error: Optional[str] = None
    details: Optional[Dict[str, Any]] = None

class SystemStatusResponse(BaseModel):
    status: str
    hostname: str
    platform: str
    uptime_seconds: float
    database_size_bytes: int
    dns_protection_enabled: bool
    blackout_active: bool
    quarantine_active: bool
    strict_mode_active: bool
    connected_collectors: List[str]
    collectors: Optional[List[CollectorHealthDTO]] = None

class CollectorHeartbeatRequest(BaseModel):
    collector: str
    collector_type: Optional[str] = None
    version: str = "1.0.0"
    status: str = "HEALTHY"
    last_error: Optional[str] = None
    metrics: Optional[Dict[str, Any]] = None

class CollectorHeartbeatResponse(BaseModel):
    success: bool
    collector: str
    status: str
    server_time_utc: float

# ----------------------------------------------------
# ACTIVITY INGESTION & RAW EVENTS
# ----------------------------------------------------
class IngestEventRequest(BaseModel):
    device_id: str = "desktop-primary"
    platform: str = "windows"
    collector: str = "native"
    event_type: str
    timestamp_utc: float
    app_name: Optional[str] = None
    process_name: Optional[str] = None
    window_title: Optional[str] = None
    url: Optional[str] = None
    tab_title: Optional[str] = None
    virtual_desktop: Optional[str] = "Desktop 1"
    raw_payload: Optional[Dict[str, Any]] = None

class BrowserEventRequest(BaseModel):
    browser_name: str = "Chrome"
    window_id: int
    tab_id: int
    url: str
    tab_title: str
    event_type: str
    is_active: bool = True
    timestamp_utc: Optional[float] = None

class IngestBatchResponse(BaseModel):
    success: bool
    processed_count: int
    message: str

class RawEventDTO(BaseModel):
    id: int
    device_id: str
    platform: str
    collector: str
    event_type: str
    timestamp_utc: float
    timestamp_iso: str
    app_name: Optional[str] = None
    process_name: Optional[str] = None
    window_title: Optional[str] = None
    url: Optional[str] = None
    normalized_url: Optional[str] = None
    domain: Optional[str] = None
    tab_title: Optional[str] = None
    virtual_desktop: Optional[str] = None
    raw_payload: Optional[Dict[str, Any]] = None

class ActivityEventsPageResponse(BaseModel):
    items: List[RawEventDTO]
    next_cursor: Optional[str] = None
    has_more: bool = False
    total_returned: int
    start_utc: float
    end_utc: float
    period_start_iso: str
    period_end_iso: str

# ----------------------------------------------------
# ACTIVITY SESSIONS & COVERAGE
# ----------------------------------------------------
class ActivitySessionDTO(BaseModel):
    id: str
    device_id: str
    platform: str
    collector: str
    app_name: str
    process_name: Optional[str]
    window_title: Optional[str]
    browser_name: Optional[str]
    domain: Optional[str]
    normalized_url: Optional[str]
    tab_title: Optional[str]
    start_utc: float
    end_utc: float
    duration_seconds: float
    active_seconds: float
    passive_seconds: float
    idle_seconds: float
    virtual_desktop: Optional[str]
    category: str
    is_closed: bool
    termination_reason: Optional[str] = "NORMAL_TRANSITION"
    start_iso: Optional[str] = None
    end_iso: Optional[str] = None

class ActivitySessionsPageResponse(BaseModel):
    items: List[ActivitySessionDTO]
    next_cursor: Optional[str] = None
    has_more: bool = False
    total_returned: int
    start_utc: Optional[float] = None
    end_utc: Optional[float] = None

class ActivityCoverageInfo(BaseModel):
    requested_interval: Dict[str, Any]
    status: str  # COMPLETE, PARTIAL, UNKNOWN
    collectors_available: List[str]
    active_collectors: List[str] = Field(default_factory=list)
    timezone: str = "UTC"
    period_start_utc: float = 0.0
    period_end_utc: float = 0.0
    period_start_iso: str = ""
    period_end_iso: str = ""
    expected_span_seconds: float = 0.0
    total_observed_seconds: float = 0.0
    coverage_ratio: float = 0.0
    first_observed_utc: Optional[float] = None
    last_observed_utc: Optional[float] = None
    first_observed_iso: Optional[str] = None
    last_observed_iso: Optional[str] = None
    observed_span_seconds: float = 0.0
    total_active_seconds: float = 0.0
    total_idle_seconds: float = 0.0
    gap_count: int = 0
    total_gap_seconds: float = 0.0
    gaps: List[Dict[str, Any]] = Field(default_factory=list)
    retention_status: str = "AVAILABLE"  # AVAILABLE, PARTIAL, EXPIRED, NOT_YET_COLLECTED

class ActivitySummaryResponse(BaseModel):
    date_str: str
    timezone: Optional[str] = "UTC"
    period_start_utc: Optional[float] = None
    period_end_utc: Optional[float] = None
    period_start_iso: Optional[str] = None
    period_end_iso: Optional[str] = None
    total_active_seconds: float
    total_passive_seconds: float
    total_idle_seconds: float
    productive_seconds: float
    entertainment_seconds: float
    context_switches: int
    longest_focus_seconds: float
    top_apps: List[Dict[str, Any]]
    top_domains: List[Dict[str, Any]]
    top_routes: List[Dict[str, Any]]
    youtube_stats: Dict[str, Any]
    virtual_desktops: List[Dict[str, Any]]
    hourly_distribution: List[Dict[str, Any]]
    coverage: Optional[ActivityCoverageInfo] = None

# ----------------------------------------------------
# DNS FIREWALL, DESIRED STATE & BLACKOUT
# ----------------------------------------------------
class BlackoutInfo(BaseModel):
    active: bool
    start: str = "23:00"
    end: str = "06:00"
    message: Optional[str] = None

class FocusModeInfo(BaseModel):
    active: bool = False
    started_at_utc: float = 0.0
    expires_at_utc: float = 0.0
    duration_seconds: int = 0
    seconds_remaining: float = 0.0

class FocusTimerStartRequest(BaseModel):
    hours: int = Field(0, ge=0, le=168)
    minutes: int = Field(0, ge=0, le=59)

class FocusTimerResponse(BaseModel):
    success: bool
    message: str
    dns_enabled: bool
    focus_mode: FocusModeInfo

class DnsStatusResponse(BaseModel):
    dns_enabled: bool
    effective_protection_active: bool
    blackout: BlackoutInfo
    focus_mode: Optional[FocusModeInfo] = None
    quarantine_active: bool
    block_threats_enabled: bool
    block_adult_enabled: bool
    block_ads_trackers_enabled: bool
    youtube_restricted_enabled: bool = False
    threats_count: int
    adult_count: int
    ads_trackers_count: int
    user_blocklist_count: int
    user_allowlist_count: int
    total_queries: int
    blocked_queries: int
    dns_resolver_listening: bool
    dns_port: int
    upstream_primary: str
    upstream_secondary: str
    shield_upstream: Optional[Dict[str, Any]] = None
    always_on_enabled: Optional[bool] = None
    always_on_upstream: Optional[Dict[str, Any]] = None
    adapter_status: Optional[Dict[str, Any]] = None
    is_admin: Optional[bool] = None
    is_shield_routed: Optional[bool] = None
    has_ipv6_leak: Optional[bool] = None

class DnsToggleRequest(BaseModel):
    enabled: bool

class DnsToggleResponse(BaseModel):
    success: bool
    dns_enabled: bool
    reason: Optional[str] = None
    message: str
    blackout: Optional[BlackoutInfo] = None

class DnsDesiredStateRequest(BaseModel):
    enabled: bool

class DnsDesiredStateResponse(BaseModel):
    requested_enabled: bool
    current_enabled: bool
    success: bool
    blocked: bool
    reason: Optional[str] = None
    message: str
    blackout: BlackoutInfo
    quarantine_active: bool
    strict_mode_active: bool

class DomainRuleCreateRequest(BaseModel):
    domain: str
    rule_type: str = Field(..., pattern="^(ALLOW|BLOCK)$")
    passcode: str = Field(..., description="Authorization passcode (150805) required to add domains")

class PendingRemovalDTO(BaseModel):
    request_id: int
    operation: str
    effective_at_utc: float
    seconds_remaining: float

class DomainRuleDTO(BaseModel):
    id: int
    domain: str
    rule_type: str
    is_enabled: bool
    source: str
    created_at: float
    updated_at: float
    pending_removal: Optional[PendingRemovalDTO] = None

class DomainChangeRequestDTO(BaseModel):
    id: int
    domain: str
    operation: str
    status: str
    effective_at_utc: float
    seconds_remaining: float

class DnsQueryLogDTO(BaseModel):
    id: int
    timestamp_utc: float
    domain: str
    query_type: str
    decision: str
    reason: Optional[str]
    client_ip: Optional[str]

# ----------------------------------------------------
# QUARANTINE & BEHAVIOURAL CONTROL
# ----------------------------------------------------
class QuarantineCreateRequest(BaseModel):
    target_type: str = Field(..., pattern="^(DOMAIN|APP)$")
    target_value: str
    duration_minutes: int = Field(..., ge=1, le=1440)
    reason: Optional[str] = "Personal Focus Protocol"

class QuarantineRecordDTO(BaseModel):
    id: int
    target_type: str
    target_value: str
    duration_minutes: int
    started_at_utc: float
    expires_at_utc: float
    remaining_seconds: float
    is_active: bool
    reason: Optional[str]

class DomainChangeRequestDTO(BaseModel):
    id: int
    domain: str
    operation: str
    status: str
    created_at_utc: float
    effective_at_utc: float
    remaining_seconds: float
    created_timezone: str
    can_cancel: bool

# ----------------------------------------------------
# STRICT MODE
# ----------------------------------------------------
class StrictModeStatusResponse(BaseModel):
    is_enabled: bool
    is_locked: bool
    unlock_delay_minutes: int
    unlock_request_timestamp: float
    temporary_unlock_until: float
    countdown_remaining_seconds: float
    emergency_window_remaining_seconds: float

class StrictModeEnableRequest(BaseModel):
    passcode: str

class StrictModeVerifyRequest(BaseModel):
    passcode: str

# ----------------------------------------------------
# CONFIGURATION, RETENTION & SETTINGS
# ----------------------------------------------------
class RetentionPolicyDTO(BaseModel):
    raw_events_days: int = 30
    sessions_days: int = 90
    daily_aggregates_days: int = 365
    dns_queries_days: int = 7
    quarantine_history_days: int = 180
    audit_log_days: int = 365

class RetentionStatusResponse(BaseModel):
    policies: RetentionPolicyDTO
    earliest_raw_event_utc: Optional[float] = None
    earliest_raw_event_iso: Optional[str] = None
    earliest_session_utc: Optional[float] = None
    earliest_session_iso: Optional[str] = None
    earliest_aggregate_date: Optional[str] = None
    current_time_utc: float
    current_time_iso: str

class SettingsDTO(BaseModel):
    url_generalization_threshold_seconds: int
    tab_title_persistence_threshold_seconds: int
    idle_timeout_seconds: int
    dns_protection_enabled: bool
    block_threats_enabled: bool
    block_adult_enabled: bool
    block_ads_trackers_enabled: bool
    youtube_restricted_enabled: bool = False
    blackout_start: str
    blackout_end: str
    upstream_dns_primary: str
    upstream_dns_secondary: str
    data_retention_days: int
    retention_policies: Optional[RetentionPolicyDTO] = None

class SettingsUpdateRequest(BaseModel):
    url_generalization_threshold_seconds: Optional[int] = None
    tab_title_persistence_threshold_seconds: Optional[int] = None
    idle_timeout_seconds: Optional[int] = None
    block_threats_enabled: Optional[bool] = None
    block_adult_enabled: Optional[bool] = None
    block_ads_trackers_enabled: Optional[bool] = None
    youtube_restricted_enabled: Optional[bool] = None
    blackout_start: Optional[str] = None
    blackout_end: Optional[str] = None
    upstream_dns_primary: Optional[str] = None
    upstream_dns_secondary: Optional[str] = None
    data_retention_days: Optional[int] = None
