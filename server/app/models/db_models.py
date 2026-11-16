"""
Lemon SQLAlchemy Database Models.
Structured SQLite storage with comprehensive indexing for rapid local reporting.
"""
import uuid
from sqlalchemy import (
    Column, Integer, Float, String, Boolean, Text, Index
)
from sqlalchemy.orm import declarative_base

Base = declarative_base()

class SettingsModel(Base):
    __tablename__ = "settings"
    key = Column(String(128), primary_key=True)
    value = Column(Text, nullable=False)
    updated_at = Column(Float, nullable=False)

class RawEventModel(Base):
    __tablename__ = "raw_events"
    id = Column(Integer, primary_key=True, autoincrement=True)
    device_id = Column(String(64), nullable=False, default="desktop-primary")
    platform = Column(String(32), nullable=False, default="windows")
    collector = Column(String(32), nullable=False, default="native", index=True)
    event_type = Column(String(64), nullable=False, index=True)
    timestamp_utc = Column(Float, nullable=False, index=True)
    app_name = Column(String(128), nullable=True, index=True)
    process_name = Column(String(128), nullable=True)
    window_title = Column(String(512), nullable=True)
    url = Column(Text, nullable=True)
    tab_title = Column(String(512), nullable=True)
    virtual_desktop = Column(String(64), nullable=True)
    raw_payload = Column(Text, nullable=True)

    __table_args__ = (
        Index("idx_raw_events_timestamp_type", "timestamp_utc", "event_type"),
        Index("idx_raw_events_ts_id", "timestamp_utc", "id"),
        Index("idx_raw_events_collector_ts", "collector", "timestamp_utc"),
        Index("idx_raw_events_type_ts", "event_type", "timestamp_utc"),
    )

class ActivitySessionModel(Base):
    __tablename__ = "activity_sessions"
    id = Column(String(64), primary_key=True, default=lambda: str(uuid.uuid4()))
    device_id = Column(String(64), nullable=False, default="desktop-primary")
    platform = Column(String(32), nullable=False, default="windows")
    collector = Column(String(32), nullable=False, default="native", index=True)
    app_name = Column(String(128), nullable=False, index=True)
    process_name = Column(String(128), nullable=True)
    window_title = Column(String(512), nullable=True)
    browser_name = Column(String(64), nullable=True)
    domain = Column(String(256), nullable=True, index=True)
    normalized_url = Column(Text, nullable=True)
    tab_title = Column(String(512), nullable=True)
    start_utc = Column(Float, nullable=False, index=True)
    end_utc = Column(Float, nullable=False, index=True)
    duration_seconds = Column(Float, nullable=False, default=0.0)
    active_seconds = Column(Float, nullable=False, default=0.0)
    passive_seconds = Column(Float, nullable=False, default=0.0)
    idle_seconds = Column(Float, nullable=False, default=0.0)
    virtual_desktop = Column(String(64), nullable=True, default="Desktop 1")
    category = Column(String(64), nullable=False, default="Other", index=True)
    is_closed = Column(Boolean, nullable=False, default=True)
    termination_reason = Column(String(64), nullable=True, default="NORMAL_TRANSITION")

    __table_args__ = (
        Index("idx_sessions_start_end", "start_utc", "end_utc"),
        Index("idx_sessions_start_id", "start_utc", "id"),
        Index("idx_sessions_app_start", "app_name", "start_utc"),
        Index("idx_sessions_domain_start", "domain", "start_utc"),
        Index("idx_sessions_collector_start", "collector", "start_utc"),
    )

class CollectorHealthModel(Base):
    __tablename__ = "collector_health"
    collector_id = Column(String(64), primary_key=True)
    collector_type = Column(String(32), nullable=False)  # native_windows, browser_extension, python_companion
    version = Column(String(32), nullable=False, default="1.0.0")
    first_seen_utc = Column(Float, nullable=False)
    last_seen_utc = Column(Float, nullable=False, index=True)
    last_heartbeat_utc = Column(Float, nullable=False)
    last_event_utc = Column(Float, nullable=True)
    last_event_type = Column(String(64), nullable=True)
    total_events_ingested = Column(Integer, nullable=False, default=0)
    status = Column(String(32), nullable=False, default="CONNECTED")  # CONNECTED, STALE, DISCONNECTED, IDLE_SUSPENDED
    last_error = Column(Text, nullable=True)
    details_json = Column(Text, nullable=True)

class DailyAggregateModel(Base):
    __tablename__ = "daily_aggregates"
    id = Column(Integer, primary_key=True, autoincrement=True)
    date_str = Column(String(10), unique=True, nullable=False, index=True)  # YYYY-MM-DD
    total_active_seconds = Column(Float, nullable=False, default=0.0)
    total_passive_seconds = Column(Float, nullable=False, default=0.0)
    total_idle_seconds = Column(Float, nullable=False, default=0.0)
    top_apps_json = Column(Text, nullable=False, default="[]")
    top_domains_json = Column(Text, nullable=False, default="[]")
    top_routes_json = Column(Text, nullable=False, default="[]")
    youtube_stats_json = Column(Text, nullable=False, default="{}")
    context_switches_count = Column(Integer, nullable=False, default=0)
    focus_sessions_count = Column(Integer, nullable=False, default=0)
    updated_at = Column(Float, nullable=False)

class DomainRuleModel(Base):
    __tablename__ = "domain_rules"
    id = Column(Integer, primary_key=True, autoincrement=True)
    domain = Column(String(256), unique=True, nullable=False, index=True)
    rule_type = Column(String(16), nullable=False)  # 'ALLOW' or 'BLOCK'
    is_enabled = Column(Boolean, nullable=False, default=True)
    source = Column(String(32), nullable=False, default="USER")
    created_at = Column(Float, nullable=False)
    updated_at = Column(Float, nullable=False)

class DnsQueryLogModel(Base):
    __tablename__ = "dns_queries"
    id = Column(Integer, primary_key=True, autoincrement=True)
    timestamp_utc = Column(Float, nullable=False, index=True)
    domain = Column(String(256), nullable=False, index=True)
    query_type = Column(String(16), nullable=False, default="A")
    decision = Column(String(32), nullable=False)  # ALLOW, BLOCK_THREAT, BLOCK_CATEGORY, BLOCK_USER
    reason = Column(String(64), nullable=True)
    client_ip = Column(String(64), nullable=True)

    __table_args__ = (
        Index("idx_dns_queries_time_decision", "timestamp_utc", "decision"),
    )

class QuarantineRecordModel(Base):
    __tablename__ = "quarantine_records"
    id = Column(Integer, primary_key=True, autoincrement=True)
    target_type = Column(String(16), nullable=False)  # 'DOMAIN' or 'APP'
    target_value = Column(String(256), nullable=False)
    duration_minutes = Column(Integer, nullable=False)
    started_at_utc = Column(Float, nullable=False)
    expires_at_utc = Column(Float, nullable=False, index=True)
    is_active = Column(Boolean, nullable=False, default=True, index=True)
    reason = Column(String(256), nullable=True)

class DomainChangeRequestModel(Base):
    __tablename__ = "domain_change_requests"
    id = Column(Integer, primary_key=True, autoincrement=True)
    domain = Column(String(256), nullable=False, index=True)
    operation = Column(String(32), nullable=False)  # 'REMOVE_BLOCK' or 'ADD_ALLOW'
    status = Column(String(32), nullable=False, default="PENDING", index=True)  # PENDING, APPLIED, CANCELLED, REJECTED
    created_at_utc = Column(Float, nullable=False)
    effective_at_utc = Column(Float, nullable=False, index=True)
    created_timezone = Column(String(64), nullable=False, default="UTC")
    resolved_at_utc = Column(Float, nullable=True)

class StrictModeModel(Base):
    __tablename__ = "strict_mode"
    id = Column(Integer, primary_key=True)  # Single-row configuration (id=1)
    is_enabled = Column(Boolean, nullable=False, default=False)
    passcode_hash = Column(String(128), nullable=True)
    passcode_salt = Column(String(64), nullable=True)
    unlock_delay_minutes = Column(Integer, nullable=False, default=15)
    unlock_request_timestamp = Column(Float, nullable=False, default=0.0)
    temporary_unlock_until = Column(Float, nullable=False, default=0.0)
    updated_at = Column(Float, nullable=False)

class SecurityAuditModel(Base):
    __tablename__ = "security_audit"
    id = Column(Integer, primary_key=True, autoincrement=True)
    timestamp_utc = Column(Float, nullable=False, index=True)
    action = Column(String(64), nullable=False)
    details = Column(Text, nullable=True)
    success = Column(Boolean, nullable=False, default=True)
    client_ip = Column(String(64), nullable=True)
