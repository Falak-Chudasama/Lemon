"""
Offline Sync Protocol models for Lemon.
Matches Cherry's exact envelope format for native Kotlin Android client sync via Tailscale.
"""
from datetime import datetime
from typing import Any, Dict, List, Literal, Optional
from pydantic import BaseModel, ConfigDict, Field


SyncEntity = Literal[
    "snapped_app",
    "domain_rule",
    "dns_server",
    "dns_schedule",
    "dns_config",
    "focus_state",
    "quarantine_state",
    "domain_change_request",
    "strict_mode_config",
    "blocklist_source",
    "protection_config",
    "android_settings",
]

SyncAction = Literal["create", "update", "delete"]
SyncResultStatus = Literal["applied", "duplicate", "rejected"]


class SyncOperation(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    op_id: str = Field(..., alias="opId", min_length=1)
    entity: SyncEntity
    record_id: str = Field(..., alias="recordId", min_length=1)
    action: SyncAction
    fields: Dict[str, Any] = Field(default_factory=dict)
    edited_at: datetime = Field(..., alias="editedAt")


class SyncRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    client_id: str = Field(default="android", alias="clientId")
    ops: List[SyncOperation] = Field(default_factory=list)
    include_snapshot: bool = Field(default=True, alias="includeSnapshot")


class SyncOpResult(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    op_id: str = Field(..., alias="opId")
    entity: SyncEntity
    record_id: str = Field(..., alias="recordId")
    action: SyncAction
    status: SyncResultStatus
    reason: Optional[str] = None


class SyncResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    results: List[SyncOpResult]
    server_time: str = Field(..., alias="serverTime")
    snapshot: Optional[Dict[str, Any]] = None
