# Lemon Desktop API Specification (`Lemon API.md`)

Authoritative specification for Lemon Desktop: a local-first Windows activity intelligence platform, RFC 1035 DNS firewall, and behavioural self-control system.

---

## 1. API Overview

Lemon Desktop exposes a high-performance local REST and WebSocket API implemented in asynchronous Python (FastAPI). It coordinates desktop activity intelligence, hierarchical URL normalisation, DNS packet filtering, mandatory night-time Blackout enforcement, quarantine rules, and Strict Mode friction.

Every exposed endpoint documented herein is fully implemented, covered by automated test suites (`server/tests`), and verified against live running services.

---

## 2. Base URL and Network Bindings

Following Fruit ecosystem conventions established in `/basket/Fruits.md`:

| Attribute | Local Direct URL | Reverse Proxy URL |
| :--- | :--- | :--- |
| **API Base URL** | `http://127.0.0.6:10000/api/v1` | `https://api.lemon.jam/api/v1` |
| **WebSocket URL** | `ws://127.0.0.6:10000/api/v1/ws/live` | `wss://lemon.jam/api/v1/ws/live` |
| **Frontend Web Client** | `http://127.0.0.6:5080` (Dev) / `dist` | `https://lemon.jam` |
| **Authoritative DNS** | `127.0.0.6:53` (UDP & TCP) | — |
| **DNS Test/Fallback Port**| `127.0.0.6:5353` (UDP & TCP) | — |

---

## 3. Authentication & Access Control

- **Binding**: Local-only loopback (`127.0.0.6` / `127.0.0.1`).
- **CORS**: Restricted strictly to Fruit family domains (`*.jam`, `localhost`, `127.0.0.X`).
- **No User Accounts**: Lemon is 100% local-first. There are no cloud accounts, remote telemetry, or external analytics.
- **Strict Mode Passcode**: Sensitive behavioral configurations (Quarantine cancellation, emergency modifications, DNS bypass) require PBKDF2-HMAC-SHA256 authenticated passcodes and emergency delays.

---

## 4. Keyset Pagination Protocol

High-frequency activity events and reconstructed sessions use **stable keyset pagination** based on `(timestamp_utc, id)` tuples. Keyset pagination prevents skipped or duplicate records during pagination when new events arrive concurrently.

### 4.1 Cursor Structure
The pagination cursor is an opaque, URL-safe base64-encoded JSON array containing the exact UTC timestamp and record tiebreaker ID of the last item on the previous page:
`[float(timestamp_utc), str(id)]`

- **Encoding**: `base64url([timestamp_utc, id])`
- **Direction**: Forward chronological stream (`order="asc"`, default) or reverse stream (`order="desc"`).

### 4.2 Query Parameters for Paginated Endpoints
| Parameter | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `start_utc` | `float` | Optional | Inclusive start timestamp in Unix epoch seconds |
| `end_utc` | `float` | Optional | Exclusive end timestamp in Unix epoch seconds |
| `limit` | `int` | Optional | Maximum records per page (default: 50 for sessions, 100 for events; max: 1000) |
| `cursor` | `string` | Optional | Opaque cursor returned by `next_cursor` from the prior page |
| `order` | `string` | Optional | Sort order: `"asc"` (chronological forward stream, default) or `"desc"` |

---

## 5. System, Health & Retention Endpoints

### 5.1 Health Check (`GET /api/v1/system/health`)
Verifies service liveness, database status, DNS server status, and protection state.

- **Method**: `GET`
- **Path**: `/api/v1/system/health`
- **Response**: `200 OK`

```json
{
  "status": "healthy",
  "service": "lemon-desktop",
  "version": "1.0.0",
  "database_ok": true,
  "dns_service_ok": true,
  "blackout_active": false,
  "strict_mode_active": false,
  "timestamp_utc": 1794756538.221
}
```

### 5.2 System Telemetry & Status (`GET /api/v1/system/status`)
Detailed process, platform, uptime, database size, and active collector inventory.

- **Method**: `GET`
- **Path**: `/api/v1/system/status`
- **Response**: `200 OK`

```json
{
  "status": "running",
  "hostname": "WORKSTATION",
  "platform": "win32",
  "uptime_seconds": 1284.5,
  "database_size_bytes": 102400,
  "dns_protection_enabled": true,
  "blackout_active": false,
  "quarantine_active": false,
  "strict_mode_active": false,
  "connected_collectors": [
    "native-windows-collector",
    "chromium-extension"
  ],
  "collectors": [
    {
      "collector_id": "native-windows-collector",
      "collector_type": "native_windows",
      "version": "1.0.0",
      "status": "CONNECTED",
      "first_seen_utc": 1794801000.0,
      "last_seen_utc": 1794801375.0,
      "last_heartbeat_utc": 1794801375.0,
      "last_event_utc": 1794801360.0,
      "last_event_type": "WINDOW_FOCUS",
      "total_events_ingested": 1420,
      "last_error": null,
      "details": {}
    }
  ]
}
```

### 5.3 Collector Health & State Machine (`GET /api/v1/system/collectors`)
Exposes detailed health, event metrics, and connectivity states for all registered collectors.

- **Method**: `GET`
- **Path**: `/api/v1/system/collectors`
- **Response**: `200 OK` (`List[CollectorHealthDTO]`)

#### Collector State Definitions:
- `CONNECTED`: Active heartbeats or events within the last 45s (native) or 60s (browser extension).
- `STALE`: Heartbeat delayed between 45s and 300s.
- `IDLE_SUSPENDED`: Specifically for Chromium Manifest V3 service workers when inactive tabs are idle (< 600s without activity). Differentiates between browser suspension and actual collector failure.
- `DISCONNECTED`: No telemetry or heartbeats for > 300s (native) or > 600s (browser).

```json
[
  {
    "collector_id": "native-windows-collector",
    "collector_type": "native_windows",
    "version": "1.0.0",
    "status": "CONNECTED",
    "first_seen_utc": 1794801000.0,
    "last_seen_utc": 1794801375.0,
    "last_heartbeat_utc": 1794801375.0,
    "last_event_utc": 1794801360.0,
    "last_event_type": "WINDOW_FOCUS",
    "total_events_ingested": 1420,
    "last_error": null,
    "details": {}
  },
  {
    "collector_id": "chromium-extension",
    "collector_type": "browser_extension",
    "version": "1.2.0",
    "status": "IDLE_SUSPENDED",
    "first_seen_utc": 1794801005.0,
    "last_seen_utc": 1794801200.0,
    "last_heartbeat_utc": 1794801200.0,
    "last_event_utc": 1794801180.0,
    "last_event_type": "TAB_ACTIVATE",
    "total_events_ingested": 450,
    "last_error": null,
    "details": {}
  }
]
```

### 5.4 Tiered Data Retention Status (`GET /api/v1/system/retention`)
Exposes Lemon's tiered retention policies and the earliest available timestamps stored across tables in SQLite.

- **Method**: `GET`
- **Path**: `/api/v1/system/retention`
- **Response**: `200 OK`

#### Retention Guarantees:
| Data Category | Configured Retention | Granularity |
| :--- | :--- | :--- |
| **Raw Events** | 30 Days | Full millisecond timestamped event stream |
| **Activity Sessions** | 90 Days | Continuous reconstructed app & domain sessions |
| **Daily Aggregates** | 365 Days | High-level daily totals, app/domain ranking, focus stats |
| **DNS Query Logs** | 7 Days | Individual resolved queries and block reasons |
| **Quarantine History**| 180 Days | Audit trail of focus quarantine records |
| **Audit Logs** | 365 Days | Strict Mode activations, emergency count-downs |

#### Response Schema
```json
{
  "policies": {
    "raw_events_days": 30,
    "sessions_days": 90,
    "daily_aggregates_days": 365,
    "dns_queries_days": 7,
    "quarantine_history_days": 180,
    "audit_log_days": 365
  },
  "earliest_raw_event_utc": 1792209600.0,
  "earliest_raw_event_iso": "2026-10-17T04:00:00+00:00",
  "earliest_session_utc": 1787025600.0,
  "earliest_session_iso": "2026-08-18T04:00:00+00:00",
  "earliest_aggregate_date": "2025-11-16",
  "current_time_utc": 1794801375.0,
  "current_time_iso": "2026-11-16T03:56:15+00:00"
}
```

---

## 6. DNS Status & Desired State Endpoints

### 6.1 Get DNS Status (`GET /api/v1/dns/status`)
Returns real-time status of the local DNS resolver, active feed counts, and query metrics.

- **Method**: `GET`
- **Path**: `/api/v1/dns/status`
- **Response**: `200 OK`

```json
{
  "dns_enabled": true,
  "effective_protection_active": true,
  "blackout": {
    "active": false,
    "start": "23:00",
    "end": "06:00",
    "message": null
  },
  "quarantine_active": false,
  "block_threats_enabled": true,
  "block_adult_enabled": false,
  "block_ads_trackers_enabled": false,
  "threats_count": 189700,
  "adult_count": 77921,
  "ads_trackers_count": 164028,
  "user_blocklist_count": 5,
  "user_allowlist_count": 2,
  "total_queries": 420,
  "blocked_queries": 32,
  "dns_resolver_listening": true,
  "dns_port": 53,
  "upstream_primary": "1.1.1.1",
  "upstream_secondary": "9.9.9.9"
}
```

### 6.2 Set DNS Desired State (`PUT /api/v1/dns/state`)
Idempotently sets the desired DNS firewall state. Enforces the strict non-bypassable rejection matrix:

1. **Blackout Window (23:00 to 06:00)**: Any disable request is authoritatively blocked.
2. **Active Quarantine**: If any domain or app quarantine is running, disable is blocked.
3. **Strict Mode Lock**: If Strict Mode is active and outside the emergency unlock window, disable is blocked.

- **Method**: `PUT`
- **Path**: `/api/v1/dns/state`
- **Request**:
  ```json
  {
    "enabled": false
  }
  ```

#### Response when Allowed (`200 OK`)
```json
{
  "requested_enabled": false,
  "current_enabled": false,
  "success": true,
  "blocked": false,
  "reason": null,
  "message": "DNS protection disabled.",
  "blackout": { "active": false, "start": "23:00", "end": "06:00", "message": null },
  "quarantine_active": false,
  "strict_mode_active": false
}
```

#### Response when Blocked by Blackout (`200 OK`)
```json
{
  "requested_enabled": false,
  "current_enabled": true,
  "success": false,
  "blocked": true,
  "reason": "BLACKOUT_ACTIVE",
  "message": "DNS protection cannot be disabled between 23:00 and 06:00 (Mandatory Blackout).",
  "blackout": { "active": true, "start": "23:00", "end": "06:00", "message": "Mandatory Blackout active" },
  "quarantine_active": false,
  "strict_mode_active": false
}
```

---

## 7. Activity Intelligence Endpoints

### 7.1 Ingest Event or Batch (`POST /api/v1/activity/ingest`)
Receives state transitions from collectors. Accepts either a single JSON object or a batch array of events.

- **Method**: `POST`
- **Path**: `/api/v1/activity/ingest`
- **Request (Batch Array)**:
  ```json
  [
    {
      "device_id": "desktop-primary",
      "platform": "windows",
      "collector": "native-windows-collector",
      "event_type": "WINDOW_FOCUS",
      "timestamp_utc": 1794756000.0,
      "app_name": "Code.exe",
      "process_name": "Code.exe",
      "window_title": "activity_service.py - Lemon",
      "virtual_desktop": "Desktop 1"
    },
    {
      "device_id": "desktop-primary",
      "platform": "windows",
      "collector": "chromium-extension",
      "event_type": "TAB_ACTIVATE",
      "timestamp_utc": 1794756100.0,
      "app_name": "chrome.exe",
      "process_name": "chrome.exe",
      "window_title": "FastAPI Docs",
      "url": "https://fastapi.tiangolo.com/tutorial",
      "tab_title": "FastAPI Docs",
      "virtual_desktop": "Desktop 1"
    }
  ]
  ```

- **Response (`200 OK`)**:
  ```json
  {
    "success": true,
    "processed_count": 2,
    "message": "2 event(s) processed"
  }
  ```

### 7.2 Collector Heartbeat (`POST /api/v1/activity/heartbeat`)
Heartbeat signal transmitted by collectors every 30–60 seconds to maintain active registration.

- **Method**: `POST`
- **Path**: `/api/v1/activity/heartbeat`
- **Request**:
  ```json
  {
    "collector": "native-windows-collector",
    "collector_type": "native_windows",
    "version": "1.0.0",
    "last_error": null,
    "metrics": {
      "buffer_size": 0,
      "events_sent": 420
    }
  }
  ```

- **Response (`200 OK`)**:
  ```json
  {
    "success": true,
    "collector": "native-windows-collector",
    "status": "HEALTHY",
    "server_time_utc": 1794801375.0
  }
  ```

### 7.3 Historical Activity Events (`GET /api/v1/activity/events`)
Retrieves chronologically ordered raw activity events for an arbitrary historical interval using drift-free keyset pagination.

- **Method**: `GET`
- **Path**: `/api/v1/activity/events`
- **Query Parameters**:
  - `start_utc` (`float`, optional): Inclusive start Unix timestamp.
  - `end_utc` (`float`, optional): Exclusive end Unix timestamp.
  - `event_type` (`string`, optional): Filter by event type (`WINDOW_FOCUS`, `TAB_ACTIVATE`, etc.).
  - `collector` (`string`, optional): Filter by collector identifier.
  - `limit` (`int`, optional, default: 100, max: 1000): Maximum events returned per page.
  - `cursor` (`string`, optional): Opaque base64 keyset cursor.

#### Response (`200 OK`)
```json
{
  "items": [
    {
      "id": 104,
      "device_id": "desktop-primary",
      "platform": "windows",
      "collector": "native-windows-collector",
      "event_type": "WINDOW_FOCUS",
      "timestamp_utc": 1794756000.0,
      "timestamp_iso": "2026-11-15T15:20:00+00:00",
      "app_name": "Code.exe",
      "process_name": "Code.exe",
      "window_title": "Lemon API.md - Lemon",
      "url": null,
      "normalized_url": null,
      "domain": null,
      "tab_title": null,
      "virtual_desktop": "Desktop 1",
      "raw_payload": null
    }
  ],
  "next_cursor": "WzE3OTQ3NTYwMDAuMCwgIjEwNCJd",
  "has_more": true,
  "total_returned": 1,
  "start_utc": 1794750000.0,
  "end_utc": 1794760000.0,
  "period_start_iso": "2026-11-15T13:40:00+00:00",
  "period_end_iso": "2026-11-15T16:26:40+00:00"
}
```

### 7.4 Historical Reconstructed Sessions (`GET /api/v1/activity/sessions`)
Retrieves reconstructed continuous activity sessions with termination reasons. Supports both keyset cursor pagination and backward-compatible offset queries.

- **Method**: `GET`
- **Path**: `/api/v1/activity/sessions`
- **Query Parameters**:
  - `start_utc` (`float`, optional): Inclusive start timestamp.
  - `end_utc` (`float`, optional): Exclusive end timestamp.
  - `app_name` (`string`, optional): Filter by application name.
  - `collector` (`string`, optional): Filter by collector.
  - `category` (`string`, optional): Filter by category (`Development`, `Browsing`, `Work`, etc.).
  - `limit` (`int`, optional, default: 50, max: 500): Records per page.
  - `cursor` (`string`, optional): Keyset cursor for pagination.
  - `offset` (`int`, optional): Legacy offset pagination parameter.
  - `order` (`string`, optional): `"asc"` (chronological, default for interval streams) or `"desc"`.

#### Supported `termination_reason` Values:
- `NORMAL_TRANSITION`: User cleanly switched to another window, tab, or application.
- `IDLE_TIMEOUT`: User stopped input for > 180s without explicit application change.
- `SHUTDOWN`: Service shutdown or machine sleep/restart interrupted session.

#### Response (`200 OK`)
```json
{
  "items": [
    {
      "id": "c1f72a9e-8c3b-4d5e-9f0a-1b2c3d4e5f6a",
      "device_id": "desktop-primary",
      "platform": "windows",
      "collector": "native-windows-collector",
      "app_name": "Code.exe",
      "process_name": "Code.exe",
      "window_title": "Lemon API.md - Lemon",
      "browser_name": null,
      "domain": null,
      "normalized_url": null,
      "tab_title": null,
      "start_utc": 1794756000.0,
      "end_utc": 1794758700.0,
      "duration_seconds": 2700.0,
      "active_seconds": 2700.0,
      "passive_seconds": 0.0,
      "idle_seconds": 0.0,
      "virtual_desktop": "Desktop 1",
      "category": "Development",
      "is_closed": true,
      "termination_reason": "NORMAL_TRANSITION",
      "start_iso": "2026-11-15T15:20:00+00:00",
      "end_iso": "2026-11-15T16:05:00+00:00"
    }
  ],
  "next_cursor": "WzE3OTQ3NTYwMDAuMCwgImMxZjcyYTllLThjM2ItNGQ1ZS05ZjBhLTFiMmMzZDRlNWY2YSJd",
  "has_more": false,
  "total_returned": 1,
  "start_utc": 1794750000.0,
  "end_utc": 1794760000.0
}
```

---

## 8. Analytics & Reporting Endpoints

### 8.1 Summary Endpoints with IANA Timezone Support
- `GET /api/v1/activity/today?timezone=Asia/Kolkata`
- `GET /api/v1/activity/yesterday?timezone=Asia/Kolkata`
- `GET /api/v1/activity/week?timezone=Asia/Kolkata`
- `GET /api/v1/activity/month?timezone=Asia/Kolkata`
- `GET /api/v1/activity/date/{target_date}?timezone=Asia/Kolkata`
- `GET /api/v1/activity/range?start_date=YYYY-MM-DD&end_date=YYYY-MM-DD&timezone=Asia/Kolkata`

#### Timezone Handling Guarantee:
When `timezone` is provided (e.g. `Asia/Kolkata`, `America/New_York`, `UTC`), Lemon converts midnight boundaries using standard IANA timezone definitions (`zoneinfo.ZoneInfo`).
- A day query for `2026-11-15` in `Asia/Kolkata` (+05:30) evaluates exactly from `2026-11-15T00:00:00+05:30` (2026-11-14 18:30:00 UTC) to `2026-11-16T00:00:00+05:30` (2026-11-15 18:30:00 UTC).
- Automatically accounts for Daylight Saving Time (DST) 23-hour or 25-hour transition days.

#### Response Schema (`ActivitySummaryResponse`)
```json
{
  "date_str": "2026-11-15",
  "timezone": "Asia/Kolkata",
  "period_start_utc": 1794681000.0,
  "period_end_utc": 1794767400.0,
  "period_start_iso": "2026-11-15T00:00:00+05:30",
  "period_end_iso": "2026-11-16T00:00:00+05:30",
  "total_active_seconds": 18200.0,
  "total_passive_seconds": 0.0,
  "total_idle_seconds": 1200.0,
  "productive_seconds": 14400.0,
  "entertainment_seconds": 3800.0,
  "context_switches": 28,
  "longest_focus_seconds": 3600.0,
  "top_apps": [
    {
      "app_name": "Code.exe",
      "duration_seconds": 10800.0,
      "category": "Development",
      "sessions": 4
    }
  ],
  "top_domains": [
    {
      "domain": "github.com",
      "duration_seconds": 3600.0,
      "category": "Development",
      "sessions": 6
    }
  ],
  "top_routes": [
    {
      "route": "github.com/project/*",
      "domain": "github.com",
      "title": "Project Repository",
      "duration_seconds": 2400.0
    }
  ],
  "youtube_stats": {
    "total_viewing_seconds": 3600.0,
    "shorts_seconds": 1200.0,
    "standard_video_seconds": 2400.0,
    "videos_watched_count": 3,
    "video_titles": [
      "Deep Dive into SQLite WAL Mode - YouTube",
      "Crazy Coding Life Hack #shorts - YouTube"
    ]
  },
  "virtual_desktops": [
    { "desktop": "Desktop 1", "duration_seconds": 14400.0 },
    { "desktop": "Desktop 2", "duration_seconds": 3800.0 }
  ],
  "hourly_distribution": [
    { "hour": 9, "active_seconds": 2700.0 },
    { "hour": 10, "active_seconds": 3600.0 }
  ],
  "coverage": {
    "requested_interval": {
      "start_utc": 1794681000.0,
      "end_utc": 1794767400.0,
      "timezone": "Asia/Kolkata"
    },
    "status": "PARTIAL",
    "collectors_available": [
      "native-windows-collector",
      "chromium-extension"
    ],
    "active_collectors": [
      "native-windows-collector",
      "chromium-extension"
    ],
    "timezone": "Asia/Kolkata",
    "period_start_utc": 1794681000.0,
    "period_end_utc": 1794767400.0,
    "period_start_iso": "2026-11-15T00:00:00+05:30",
    "period_end_iso": "2026-11-16T00:00:00+05:30",
    "expected_span_seconds": 86400.0,
    "total_observed_seconds": 18200.0,
    "coverage_ratio": 0.2106,
    "first_observed_utc": 1794714000.0,
    "last_observed_utc": 1794732200.0,
    "first_observed_iso": "2026-11-15T09:10:00+05:30",
    "last_observed_iso": "2026-11-15T14:13:20+05:30",
    "observed_span_seconds": 18200.0,
    "total_active_seconds": 18200.0,
    "total_idle_seconds": 1200.0,
    "gap_count": 1,
    "total_gap_seconds": 2100.0,
    "gaps": [
      {
        "gap_start_utc": 1794720000.0,
        "gap_end_utc": 1794722100.0,
        "gap_duration_seconds": 2100.0,
        "gap_type": "TELEMETRY_GAP",
        "start_utc": 1794720000.0,
        "end_utc": 1794722100.0,
        "duration_seconds": 2100.0,
        "start_iso": "2026-11-15T10:40:00+05:30",
        "end_iso": "2026-11-15T11:15:00+05:30",
        "reason": "NO_ACTIVITY_LOGGED"
      }
    ],
    "retention_status": "AVAILABLE"
  }
}
```

---

## 9. Quarantine & Strict Mode Endpoints

### 9.1 List Active Quarantines (`GET /api/v1/quarantine/status`)
```json
[
  {
    "id": 1,
    "target_type": "DOMAIN",
    "target_value": "distraction.com",
    "duration_minutes": 60,
    "started_at_utc": 1794750000.0,
    "expires_at_utc": 1794753600.0,
    "remaining_seconds": 2450.0,
    "is_active": true,
    "reason": "Personal Focus Protocol"
  }
]
```

### 9.2 Create Quarantine (`POST /api/v1/quarantine`)
Enforces an immediate temporary restriction on a target domain or application.

- **Method**: `POST`
- **Path**: `/api/v1/quarantine`
- **Request**:
  ```json
  {
    "target_type": "DOMAIN",
    "target_value": "distraction.com",
    "duration_minutes": 120,
    "reason": "Deep Work Sprint"
  }
  ```

### 9.3 Cancel Active Quarantine (`DELETE /api/v1/quarantine/{quarantine_id}`)
Cancels an active quarantine. Protected against impulsive bypass by Strict Mode:
- **If Strict Mode is locked**: Rejected with `HTTP 403 Forbidden` (`"Strict Mode Active: Emergency unlock countdown required to cancel active quarantine"`).
- **If Strict Mode is not locked or during emergency unlock window**: Cancels immediately and clears in-memory firewall rules.
- **If already inactive or expired**: Idempotent `200 OK`.

- **Method**: `DELETE`
- **Path**: `/api/v1/quarantine/{quarantine_id}`
- **Response (`200 OK`)**:
  ```json
  {
    "id": 1,
    "target_type": "DOMAIN",
    "target_value": "distraction.com",
    "duration_minutes": 120,
    "started_at_utc": 1794750000.0,
    "expires_at_utc": 1794757200.0,
    "remaining_seconds": 0.0,
    "is_active": false,
    "reason": "Deep Work Sprint"
  }
  ```

### 9.4 Strict Mode State & Emergency Protocol
Strict Mode enforces psychological friction to prevent impulsive disablement of protections.

- `GET /api/v1/quarantine/strict-mode`: Retrieves lock status and countdown timers.
- `POST /api/v1/quarantine/strict-mode/enable`: Enables Strict Mode with a PBKDF2-HMAC-SHA256 passcode (`{"passcode": "..."}`).
- `POST /api/v1/quarantine/strict-mode/verify`: Verifies passcode validity.
- `POST /api/v1/quarantine/strict-mode/emergency-countdown`: Starts the non-negotiable 15-minute countdown.
- `POST /api/v1/quarantine/strict-mode/emergency-unlock`: Unlocks a 10-minute modification window upon countdown maturity.
- `POST /api/v1/quarantine/strict-mode/emergency-cancel`: Cancels emergency countdown to re-arm protection.
- `POST /api/v1/quarantine/strict-mode/disable`: Completely disables Strict Mode (only valid while inside the emergency unlock window).

---

## 10. Cherry Historical Day Reconstruction Workflow

Cherry integrates with Lemon Desktop to reconstruct complete, timestamped desktop activities for any historical calendar day. The following 5-step sequence is the standard integration protocol:

```
+-------------------------------------------------------------------------+
|                  Cherry Historical Reconstruction Flow                  |
+-------------------------------------------------------------------------+
                                    |
     [Step 1] Query Day Summary & Boundaries
     GET /api/v1/activity/date/{YYYY-MM-DD}?timezone=Asia/Kolkata
                                    |
            +-----------------------+-----------------------+
            |                                               |
     Check `coverage.retention_status`          Inspect `coverage.gaps`
     (AVAILABLE / PARTIAL / EXPIRED)            (Sleep / break intervals)
            |                                               |
            +-----------------------+-----------------------+
                                    |
     [Step 2] Stream High-Level Sessions
     GET /api/v1/activity/sessions?start_utc={start}&end_utc={end}&limit=50
     -> Follow `next_cursor` until `has_more == false`
                                    |
     [Step 3] Stream Granular Raw Events
     GET /api/v1/activity/events?start_utc={start}&end_utc={end}&limit=100
     -> Follow `next_cursor` until `has_more == false`
                                    |
     [Step 4] Cross-Check Collector Health & Retention Policies
     GET /api/v1/system/collectors
     GET /api/v1/system/retention
                                    |
     [Done] Correlate with Cherry Pomodoros, Focus Intervals & Tasks
```

### Step 1: Query Day Summary & Coverage
Cherry queries `GET /api/v1/activity/date/2026-11-15?timezone=Asia/Kolkata`.
- Inspects `period_start_utc` and `period_end_utc` for exact midnight boundaries.
- Inspects `coverage.status` (`COMPLETE`, `PARTIAL`, `UNKNOWN`).
- Examines `coverage.gaps` to detect sleep, lunch breaks, or machine shutdown (> 300s telemetry gaps).
- Reads `top_apps`, `top_domains`, `top_routes`, and `youtube_stats`.

### Step 2: Stream Reconstructed Sessions via Keyset Cursor
Cherry fetches sessions within the exact day boundary `[period_start_utc, period_end_utc)`:
1. `GET /api/v1/activity/sessions?start_utc=1794681000.0&end_utc=1794767400.0&limit=50`
2. Reads sessions, extracting `app_name`, `domain`, `tab_title`, `duration_seconds`, and `termination_reason`.
3. If `has_more == true`, passes `cursor=next_cursor` in subsequent requests until `has_more == false`.

### Step 3: Stream Granular Timestamped Raw Events via Keyset Cursor
For detailed sub-session inspection (e.g., exact keystroke transitions, virtual desktop shifts):
1. `GET /api/v1/activity/events?start_utc=1794681000.0&end_utc=1794767400.0&limit=100`
2. Reads raw events in strictly ascending chronological order without duplicate records or drift.
3. Follows `next_cursor` until `has_more == false`.

### Step 4: Validate Collector Health
Cherry checks `GET /api/v1/system/collectors` to ensure collectors were active and distinguishes user idle time from collector failure or Chromium MV3 suspension.

### Step 5: Check Data Retention Guarantees
Cherry checks `GET /api/v1/system/retention` to know if raw events (30 days) or sessions (90 days) are expected to be present for the requested target date.

---

## 11. Error Handling and Status Codes

| HTTP Status | Meaning | Typical Scenario |
| :--- | :--- | :--- |
| `200 OK` | Request succeeded | Standard queries, idempotent updates |
| `202 Accepted` | Weakening policy queued | Adding an ALLOW rule (subject to 30-day queue) |
| `400 Bad Request` | Invalid parameters | `start_utc >= end_utc`, malformed cursor, invalid IANA timezone |
| `403 Forbidden` | Strict Mode active | Attempting to cancel active quarantine or disable DNS while locked |
| `404 Not Found` | Entity not found | Non-existent `quarantine_id` or `request_id` |
| `422 Unprocessable`| Pydantic schema validation | Missing required fields in POST/PUT body |
| `500 Server Error` | Unexpected backend fault | Database I/O error or uncaught exception |

---

## 12. Known Environmental Notes

1. **Windows Port 53 Binding**:
   - Binding port 53 system-wide requires Administrator privileges on Windows. If unprivileged, Lemon automatically falls back to listening on `127.0.0.6:5353`.
2. **Encrypted DNS Bypass (DoH / DoT)**:
   - Modern browsers with "Secure DNS" (DNS-over-HTTPS) enabled will bypass local port 53 DNS filters. Secure DNS should be set to system default for full local filtering.
3. **Chromium Manifest V3 Service Worker Lifecycle**:
   - Chrome suspends background service workers when inactive. Lemon's collector health engine reports `IDLE_SUSPENDED` rather than `DISCONNECTED` during browser inactivity under 10 minutes.
