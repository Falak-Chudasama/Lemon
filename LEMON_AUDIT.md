# Lemon Desktop — Comprehensive Technical Architecture & System Audit

**Document Classification:** Authoritative Technical Specification & Low-Level Audit  
**Target Systems:** Web Client (`client/`), Core Server (`server/`), Activity Collectors (`collector/`), Browser Extension (`extension/`), Windows OS Subsystems, Network & DNS Firewalls  
**Excluded Scope:** Android Client (`android-client/`)  
**Ecosystem Standard:** Fruit Application Framework (`/Basket/Fruits.md`)  
**Host Loopback Allocation:** `127.0.0.6`  
**Host Domain Bindings:** `lemon.jam`, `api.lemon.jam`  

---

## Table of Contents

1. [Executive Summary & High-Level System Architecture](#1-executive-summary--high-level-system-architecture)
2. [Network Topology, Serving, DNS, Domains & SSL](#2-network-topology-serving-dns-domains--ssl)
3. [Authoritative RFC 1035 DNS Resolver & Policy Engine](#3-authoritative-rfc-1035-dns-resolver--policy-engine)
4. [Activity Intelligence, Tracking & Ingestion Pipeline](#4-activity-intelligence-tracking--ingestion-pipeline)
5. [Behavioral Control: Blackout, Quarantine, Strict Mode & 30-Day Queue](#5-behavioral-control-blackout-quarantine-strict-mode--30-day-queue)
6. [Cherry Historical Day Reconstruction & Keyset Pagination Protocol](#6-cherry-historical-day-reconstruction--keyset-pagination-protocol)
7. [Storage Architecture: SQLite WAL Mode & MongoDB Dual Integration](#7-storage-architecture-sqlite-wal-mode--mongodb-dual-integration)
8. [Web Client Architecture, UI/UX & Design System](#8-web-client-architecture-uiux--design-system)
9. [Complete API Endpoint Catalog & Protocol Reference](#9-complete-api-endpoint-catalog--protocol-reference)
10. [Test Suites, Verification & Health Diagnostic Tooling](#10-test-suites-verification--health-diagnostic-tooling)
11. [Configuration Files, Paths & Low-Level File Index](#11-configuration-files-paths--low-level-file-index)

---

## 1. Executive Summary & High-Level System Architecture

**Lemon Desktop** is an enterprise-grade, local-first Windows activity intelligence engine, RFC 1035 authoritative DNS firewall, and behavioral self-control platform. Operating within the private **Fruit Ecosystem** (coordinated by Basket at `127.0.0.1`), Lemon is assigned the dedicated loopback interface `127.0.0.6` and the local TLD `lemon.jam`.

Lemon performs four mission-critical functions within the desktop environment:
1. **Authoritative DNS Firewall & Threat Blocker:** Intercepts system-wide UDP/TCP DNS requests on port 53 (with automatic fallback to port 5353), filtering over 430,000 domains across cyber threat feeds (HaGeZi TIF Mini), adult content blocklists (HaGeZi NSFW), advertising/telemetry feeds (HaGeZi Multi PRO Mini), and user custom rules.
2. **Deterministic Behavioral Control:** Enforces a non-bypassable mandatory night-time Blackout protocol (23:00 to 06:00), timed application/domain quarantines, cryptographically secured Strict Mode (PBKDF2-HMAC-SHA256 with 15-minute emergency countdowns), and a 30-day delay queue for weakening filter modifications.
3. **High-Throughput Activity Intelligence:** Continuously monitors foreground window titles, active processes, physical keyboard/mouse idle states, and browser navigation events with millisecond precision, reconstructing continuous activity sessions without recording redundant database writes.
4. **Ecosystem Icon Extraction Provider:** Automatically locates Windows application executables across running processes, the Windows Registry, Start Menu shortcuts (`.lnk`), and UWP packages (`WindowsApps`), dynamically extracting high-resolution 32-bit PNG icons using `.NET` System.Drawing and exposing them to the entire Fruit ecosystem.

### Architectural Flowchart

```mermaid
flowchart TD
    subgraph WindowsClient ["Windows Desktop Environment"]
        CSharpColl["LemonCollector.cs (.NET)"]
        PyColl["collector.py (Win32 ctypes)"]
        ChromeExt["Chromium Extension (MV3)"]
        WinNet["Windows Network Stack (netsh / WMI)"]
    end

    subgraph ReverseProxy ["Nginx Reverse Proxy (127.0.0.6:80 / 443)"]
        SSLTerm["SSL Termination (*.jam certs)"]
        StaticServe["Static Client Host (client/dist)"]
        APIProxy["Reverse Proxy /api/ -> 127.0.0.6:10000"]
    end

    subgraph CoreBackend ["Lemon Server Engine (FastAPI @ 127.0.0.6:10000)"]
        MainApp["app.main (FastAPI Lifespan)"]
        DNSServer["AsyncDnsServer (UDP/TCP Port 53/5353)"]
        PolicyEng["DomainPolicyEngine (HaGeZi Feeds)"]
        ActEngine["ActivityEngine (State Machine)"]
        NormEng["HierarchicalUrlNormalizer"]
        BlackoutMgr["BlackoutManager (23:00-06:00)"]
        StrictMgr["StrictModeManager (PBKDF2)"]
        QueueMgr["DomainQueueManager (30-Day Queue)"]
        IconServ["WindowsIconService (Win32/GDI+)"]
        UpstreamMgr["UpstreamManager (Dual Resolver)"]
    end

    subgraph StorageLayer ["Persistence & Caching"]
        SQLiteDB[("SQLite WAL (lemon.db)")]
        MongoDB[("Central MongoDB (127.0.0.1:10000/lemon)")]
        DiskCache["Icon Cache (storage/icons/)"]
        DNSMemCache["DNS In-Memory TTL Cache"]
    end

    subgraph ExternalConsumers ["Ecosystem Consumers"]
        CherryApp["Cherry App (127.0.0.7 - Historical Day Reconstruction)"]
        WebDashboard["Lemon Web Client (React 18 + Vite)"]
    end

    WinNet -->|Port 53 UDP/TCP| DNSServer
    CSharpColl -->|POST /activity/ingest| APIProxy
    PyColl -->|POST /activity/ingest| APIProxy
    ChromeExt -->|POST /activity/browser-event| APIProxy

    APIProxy --> MainApp
    StaticServe --> WebDashboard
    WebDashboard -->|API / WS| APIProxy

    MainApp --> ActEngine
    MainApp --> BlackoutMgr
    MainApp --> StrictMgr
    MainApp --> QueueMgr
    MainApp --> UpstreamMgr
    
    DNSServer --> PolicyEng
    DNSServer --> DNSMemCache
    DNSServer --> UpstreamMgr
    
    ActEngine --> NormEng
    ActEngine --> SQLiteDB
    ActEngine --> MongoDB
    
    IconServ --> DiskCache
    
    CherryApp -->|Keyset Stream| APIProxy
```

---

## 2. Network Topology, Serving, DNS, Domains & SSL

Lemon adheres to the Fruit Ecosystem network specifications established in `/Basket/Fruits.md` and `/Basket/infrastructure/config.bat`.

### 2.1 Interface & Port Allocations

| Component | Protocol | Interface & Port | Reverse Proxy / Production URL | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| **Lemon API Backend** | HTTP 1.1 / WS | `127.0.0.6:10000` | `https://api.lemon.jam/api/v1` | Core FastAPI REST API and live WebSocket |
| **Lemon Live WebSocket** | WSS | `127.0.0.6:10000/api/v1/ws/live` | `wss://lemon.jam/api/v1/ws/live` | Real-time 1.5s active telemetry push stream |
| **Lemon Web Client (Dev)** | HTTP | `127.0.0.6:5080` | `http://127.0.0.6:5080` | Vite Development Server with HMR |
| **Lemon Web Client (Prod)** | HTTPS | Static File Mount | `https://lemon.jam` | Production build served via Nginx |
| **Authoritative DNS Resolver** | UDP / TCP | `127.0.0.6:53` | — | System-wide RFC 1035 local DNS filtering |
| **DNS Fallback Listener** | UDP / TCP | `127.0.0.6:5353` | — | Fallback port if unprivileged on Windows |
| **Central MongoDB Server** | TCP | `127.0.0.1:10000` | — | Fruit ecosystem shared database instance |

### 2.2 Windows Hosts File Integration

Located at `C:\Windows\System32\drivers\etc\hosts`:
```hosts
# LEMON PROJECT
# IP: 127.0.0.6
127.0.0.6 lemon.jam
127.0.0.6 api.lemon.jam
```

### 2.3 Nginx Reverse Proxy Architecture

The Nginx edge proxy (installed at `C:\nginx` and configured in `C:\nginx\conf\nginx.conf`) manages TLS termination, client routing, API proxying, and WebSocket upgrades.

#### Production Configuration for Lemon:
```nginx
# ==========================================================
# 6. LEMON — 127.0.0.6
# ==========================================================

# LEMON FRONTEND — HTTPS
server {
    listen 127.0.0.6:443 ssl;
    server_name lemon.jam;

    ssl_certificate     C:/Users/ADMIN/.certs/jam/lemon.jam.pem;
    ssl_certificate_key C:/Users/ADMIN/.certs/jam/lemon.jam-key.pem;

    client_max_body_size 100m;

    root C:/Users/ADMIN/OneDrive/CODES/Projects/Projects/Basket/fruits/lemon/client/dist;
    index index.html;

    # API Proxy and WebSocket Handling
    location /api/ {
        proxy_pass http://127.0.0.6:10000;
        proxy_http_version 1.1;

        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection $connection_upgrade;

        proxy_connect_timeout 60s;
        proxy_send_timeout 600s;
        proxy_read_timeout 600s;
        send_timeout 600s;
        proxy_buffering off;
    }

    # Cross-Ecosystem Dynamic Application Icons
    location /icons/apps/ {
        alias C:/Users/ADMIN/OneDrive/CODES/Projects/Projects/Basket/fruits/lemon/client/public/icons/apps/;
    }

    # Central Basket Icons
    location /icons/ {
        alias C:/Users/ADMIN/OneDrive/CODES/Projects/Projects/Basket/client/dist/icons/;
    }

    # Single Page Application HTML5 Routing
    location / {
        try_files $uri $uri/ /index.html;
    }
}

# LEMON API GATEWAY — HTTPS
server {
    listen 127.0.0.6:443 ssl;
    server_name api.lemon.jam;

    ssl_certificate     C:/Users/ADMIN/.certs/jam/lemon.jam.pem;
    ssl_certificate_key C:/Users/ADMIN/.certs/jam/lemon.jam-key.pem;

    location / {
        proxy_pass http://127.0.0.6:10000;
        proxy_http_version 1.1;

        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection $connection_upgrade;

        proxy_connect_timeout 60s;
        proxy_send_timeout 600s;
        proxy_read_timeout 600s;
        proxy_buffering off;
    }
}

# LEMON HTTP -> HTTPS REDIRECT
server {
    listen 127.0.0.6:80;
    server_name lemon.jam api.lemon.jam;
    return 301 https://$host$request_uri;
}
```

### 2.4 SSL Certificates & mkcert Pipeline

Certificates are generated using `mkcert` against the private `.jam` local authority:
- Certificate Path: `C:\Users\ADMIN\.certs\jam\lemon.jam.pem`
- Private Key Path: `C:\Users\ADMIN\.certs\jam\lemon.jam-key.pem`
- Subject Alternative Names (SANs): `lemon.jam`, `*.lemon.jam`, `127.0.0.6`

### 2.5 Windows Adapter DNS Integration (`dns_windows.py`)

Lemon controls the Windows network adapter DNS settings programmatically via PowerShell:
- **Querying Adapter Status:**
  ```powershell
  Get-DnsClientServerAddress -AddressFamily IPv4 | Select-Object InterfaceAlias, ServerAddresses | ConvertTo-Json
  ```
- **Enforcing Local Shield:**
  ```powershell
  Get-NetAdapter | Where-Object { $_.Status -eq 'Up' } | ForEach-Object { 
      Set-DnsClientServerAddress -InterfaceAlias $_.Name -ServerAddresses ('127.0.0.6', '<secondary_ip>') -ErrorAction SilentlyContinue 
  }
  ```
- **Resetting to DHCP:**
  ```powershell
  Get-NetAdapter | Where-Object { $_.Status -eq 'Up' } | ForEach-Object { 
      Set-DnsClientServerAddress -InterfaceAlias $_.Name -ResetServerAddresses -ErrorAction SilentlyContinue 
  }
  ```

---

## 3. Authoritative RFC 1035 DNS Resolver & Policy Engine

The DNS subsystem (`app/services/dns_server.py` and `app/services/dns_engine.py`) provides an RFC 1035 compliant DNS sinkhole and proxy written in native asynchronous Python using `dnspython`.

### 3.1 DNS Server Mechanics & Socket Layer

- **Concurrent UDP/TCP Listeners:**
  - UDP: Bound via `loop.create_datagram_endpoint(_DnsUdpProtocol)` to `(127.0.0.6, 53)`.
  - TCP: Bound via `asyncio.start_server(_handle_tcp_client)` to `(127.0.0.6, 53)`. TCP connections read the mandatory RFC 1035 2-byte big-endian message length prefix before ingesting raw wire payloads.
- **Port Privilege Graceful Fallback:**
  If port 53 cannot be bound due to Windows unprivileged user permissions (`PermissionError` / `WSAEACCES`), the startup lifespan catches the exception, updates the port to `settings.DNS_TEST_PORT` (port `5353`), and initiates binding.
- **In-Memory TTL Response Caching (`DnsCache`):**
  - Caches upstream responses indexed by `(domain.lower(), rdtype)`.
  - Computes expiry by inspecting the minimum TTL (`min(rrset.ttl)`) across all resource records in the answer section.
  - Returns cached answers synthesized with the requesting client's transaction ID.

### 3.2 Query Processing Pipeline & Decision Hierarchy

Every DNS query entering `AsyncDnsServer.handle_query()` traverses the following deterministic 7-stage pipeline:

```
[Incoming DNS Wire Query]
          |
          v
[Stage 1: Wire Parsing & Question Extraction]
          |
          v
[Stage 2: Quarantine Evaluation] --------> [Matches Active Quarantine?]
          | (No)                                       | (Yes)
          v                                            v
[Stage 3: Policy Engine Precedence]            [Synthesize NXDOMAIN (AA=1)]
  1. Threat Blocklist (HaGeZi TIF)                     |
  2. User Allowlist                                    |
  3. Adult Blocklist (HaGeZi NSFW)                     |
  4. User Blocklist                                    |
  5. Adblock/Tracker (HaGeZi Multi)                    |
          |                                            |
     (Evaluated)                                       |
          |---> [Decision != ALLOW] -------------------+
          |
        (ALLOW)
          v
[Stage 4: In-Memory TTL Cache Check] ----> [Cache Hit?] -> [Return Cached Wire]
          | (Miss)
          v
[Stage 5: Dual Upstream Resolution]
  (UDP with 1.5s Timeout -> Fallback to TCP -> Secondary Upstream)
          |
          v
[Stage 6: CNAME Cloaking Inspection]
  Inspect all CNAME records in answer section.
  Re-evaluate canonical targets against Policy Engine.
  If alias target is blocked -> Overwrite answer with NXDOMAIN.
          |
          v
[Stage 7: Response Caching, Query Logging & Wire Return]
```

### 3.3 Blocklist Feeds & Domain Ingestion

Blocklists are stored on disk under `server/data/blocklists/`:

| Feed File | Source / Upstream Feed | Domains Loaded | Purpose | Precedence Tier |
| :--- | :--- | :--- | :--- | :--- |
| `threat_blocklist.txt` | HaGeZi Threat Intelligence Feeds (TIF) Mini | ~189,700 | Malware, phishing, C2, botnets, cryptojacking | Tier 1 (Mandatory) |
| `adult_blocklist.txt` | HaGeZi Adult / NSFW Blocklist | ~77,921 | Explicit content, pornography, adult domains | Tier 3 (Configurable) |
| `adblock_blocklist.txt` | HaGeZi Multi PRO Mini | ~164,028 | Telemetry, surveillance, behavioral ad trackers | Tier 5 (Configurable) |
| In-Memory Set | User Custom Allowlist (`domain_rules`) | Dynamic | Whitelisted productivity domains | Tier 2 (Overrides 3, 4, 5) |
| In-Memory Set | User Custom Blocklist (`domain_rules`) | Dynamic | User blacklisted domains | Tier 4 |

#### Label-Walking Subdomain Matching Algorithm:
To ensure instantaneous lookup speeds without heavy regex parsing, domains are normalized to ASCII Punycode via `idna.encode()` and evaluated using right-to-left label walking:
```python
def matches_rule(self, domain: str, rule_set: Set[str]) -> bool:
    if not rule_set:
        return False
    if domain in rule_set:
        return True
    dot_idx = domain.find(".")
    while dot_idx >= 0:
        parent = domain[dot_idx + 1:]
        if parent in rule_set:
            return True
        dot_idx = domain.find(".", dot_idx + 1)
    return False
```

### 3.4 Dual Upstream Resolver Architecture (`upstream_manager.py`)

Lemon features a dual-resolver architecture to ensure seamless security when toggling between active focus filtering and baseline computer usage:

1. **Shield Upstream (Active when Shield is ON):**
   - Defaults to **AdGuard Family** (`94.140.14.15`, `94.140.15.16`).
   - Resolves through strict parental and threat filtering.
2. **Baseline Always-On Upstream (Active when Shield is PAUSED):**
   - Defaults to **AdGuard Standard** (`94.140.14.14`, `94.140.15.15`).
   - Ensures that when a user pauses Lemon's local DNS shield, their machine **does not revert to insecure ISP DHCP resolvers**. Instead, baseline ad and tracker proofing remains permanently enforced at the network adapter level.

#### Upstream Resolver Presets Catalog:
- **AdGuard Family (`adguard_family`):** `94.140.14.15` / `94.140.15.16` (Family & Strict)
- **AdGuard Standard (`adguard_default`):** `94.140.14.14` / `94.140.15.15` (Ad & Tracker Proof)
- **Cloudflare Security (`cloudflare_security`):** `1.1.1.2` / `1.0.0.2` (Malware Defense)
- **Quad9 Threat Defense (`quad9`):** `9.9.9.9` / `149.112.112.112` (Privacy & Threat Defense)
- **Cloudflare Standard (`cloudflare`):** `1.1.1.1` / `1.0.0.1` (Fast Neutral)
- **Custom Resolver:** Supports arbitrary IPv4 addresses.

---

## 4. Activity Intelligence, Tracking & Ingestion Pipeline

Lemon captures high-frequency desktop interactions using a multi-tiered collector architecture.

### 4.1 Native Windows Collector (`LemonCollector.cs`)

Implemented in C# (.NET 4.8 / .NET Core compatible), running as a high-performance background daemon (`lemon-collector.exe`).

#### Win32 APIs Utilized:
- `user32.dll!GetForegroundWindow`: Returns handle (`HWND`) of the active window.
- `user32.dll!GetWindowText`: Extracts UTF-16 window title strings up to 1024 characters.
- `user32.dll!GetWindowThreadProcessId`: Retrieves the target process PID.
- `user32.dll!GetLastInputInfo`: Fills the `LASTINPUTINFO` structure containing the tick count of the last physical user input (mouse move, keyboard click).
- `kernel32.dll!GetTickCount`: Measures elapsed time to compute physical idle duration.

#### Execution Characteristics:
- **Polling Frequency:** 1,000ms loop with `Thread.Sleep(1000)`.
- **Idle Detection:** If `(Environment.TickCount - lastInput.dwTime) >= 180,000` (180 seconds / 3 minutes), emits `IDLE_START`. On user return, emits `IDLE_END`.
- **Deduplication:** State caching suppresses duplicate event emissions when the process and title remain unchanged.
- **Asynchronous Transport:** JSON payloads are dispatched asynchronously via .NET `ThreadPool.QueueUserWorkItem` using `HttpWebRequest` with a 2,000ms timeout to prevent UI thread blocking.

### 4.2 Python Win32 Companion (`collector.py`)

A pure-Python Win32 companion used for monitoring and companion task handling:
- Uses `ctypes.windll.user32` and `ctypes.windll.kernel32`.
- Queries `kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION)` and `kernel32.QueryFullProcessImageNameW` to resolve full executable paths for active windows.
- Automatically launched as a background subprocess (`subprocess.Popen` with `CREATE_NO_WINDOW`) during FastAPI lifespan initialization in `server/app/main.py`.
- Emits periodic heartbeats every 30 seconds to `/api/v1/activity/heartbeat`.

### 4.3 Chromium Extension (Manifest V3, `extension/`)

Tracks deep tab navigations, tab switches, and window focus changes inside Google Chrome, Microsoft Edge, and Brave.
- **Manifest:** V3 service worker architecture (`background.js`).
- **Events Monitored:**
  - `chrome.tabs.onActivated`: Captures foreground tab changes.
  - `chrome.tabs.onUpdated`: Listens for `changeInfo.status === 'complete'`, URL updates, and title changes.
  - `chrome.windows.onFocusChanged`: Captures multi-window browser switching.
- **Filter Guard:** Ignores internal browser pages (`chrome://`, `edge://`).
- **Suspension Handling:** Respects Chrome Manifest V3 service worker lifecycle suspensions, keeping health checks in `IDLE_SUSPENDED` rather than failing.

### 4.4 Continuous Session Reconstruction Engine (`activity_service.py`)

The `ActivityEngine` state machine receives raw events, discards duplicates, and reconstructs contiguous focus sessions:

```
[Raw Ingested Event]
          |
          v
[Deduplication Check] -> Identical to _last_state? -> Drop (Zero DB Writes)
          | (Different)
          v
[Write to raw_events Table & MongoDB]
          |
          v
[Evaluate Context Continuity with current_session]
  - Same Application?
  - Same Normalized Route?
  - Same Virtual Desktop?
          |
    +-----+-----+
    |           |
  (Yes)        (No)
    |           |
    v           v
[Extend]   [Commit Active Session]
            - Compute duration_seconds, active_seconds, idle_seconds
            - Assign termination_reason: NORMAL_TRANSITION / IDLE_TIMEOUT / SHUTDOWN
            - Persist to activity_sessions Table & MongoDB
            - Instantiate New current_session
```

### 4.5 Hierarchical Recursive URL Normalizer (`normalizer.py`)

Lemon normalizes browser URLs dynamically using hierarchical recursive path discovery.
- **Divergence Discovery:** Tracks URL visits within a configurable time window (`threshold_seconds = 300` / 5 minutes). When segment divergence is detected across identical parent paths within the window, the diverging segment is generalized with a wildcard `*`:
  - `https://github.com/repo/issues/101` + `https://github.com/repo/issues/102` within 5 mins $\rightarrow$ `github.com/repo/issues/*`
  - Deep divergence: `https://site.com/a/b/c1` vs `https://site.com/a/b/c2` $\rightarrow$ `site.com/a/b/*`
  - Mid-level divergence: `https://site.com/a/b1/c` vs `https://site.com/a/b2/c` $\rightarrow$ `site.com/a/*`
- **Domain-Specific Rules:**
  - YouTube: Automatically classifies `/shorts/*` vs `/watch`.
  - ChatGPT: Extracts `/c/*` conversation identifiers.
  - LeetCode: Normalizes `/problems/*`.
- **Tab Title Persistence Filter:** Tab titles must remain active and unchanged for at least 300 seconds (5 minutes) before being accepted as a qualified title. This filters out loading spinners, transient page titles, and notification badges (`(1) Unread`).

### 4.6 Windows Icon Extraction Subsystem (`icon_service.py`)

Lemon provides dynamic icon extraction for Windows desktop applications:

```mermaid
flowchart TD
    Req["Request App Icon: app_name"]
    CacheCheck{"Exists in storage/icons/ or client/public/icons/apps/?"}
    ResolveExe["Find Target Executable"]
    RegQuery["Query Registry App Paths"]
    ProcQuery["Inspect Running Processes (tasklist + OpenProcess)"]
    StartMenu["Search Start Menu (.lnk)"]
    UWPQuery["Search WindowsApps"]
    WhereExe["Query where.exe"]
    Extract["Execute PowerShell System.Drawing.Icon Extract"]
    Save["Save 32-bit PNG to storage/icons/"]
    Sync["Sync to client/public/icons/apps/ & Basket dist"]

    Req --> CacheCheck
    CacheCheck -->|Yes| ReturnPath["Return Cached PNG Path"]
    CacheCheck -->|No| ResolveExe

    ResolveExe --> ProcQuery
    ProcQuery -->|Not Found| RegQuery
    RegQuery -->|Not Found| StartMenu
    StartMenu -->|Not Found| UWPQuery
    UWPQuery -->|Not Found| WhereExe

    ProcQuery -->|Found Path| Extract
    RegQuery -->|Found Path| Extract
    StartMenu -->|Found Path| Extract
    UWPQuery -->|Found Path| Extract
    WhereExe -->|Found Path| Extract

    Extract --> Save
    Save --> Sync
    Sync --> ReturnPath
```

---

## 5. Behavioral Control: Blackout, Quarantine, Strict Mode & 30-Day Queue

Lemon implements psychological friction and immutable firewall barriers to prevent impulsive digital distractions.

### 5.1 Mandatory Night-Time Blackout (`blackout_manager.py`)

- **Schedule:** 23:00 to 06:00 local time daily (overnight schedule crossing midnight).
- **Enforcement:**
  - During this window, `is_blackout_active()` returns `true`.
  - Any request to pause or disable DNS protection (`POST /api/v1/dns/disable` or `PUT /api/v1/dns/state {"enabled": false}`) is **authoritatively blocked**.
  - Returns `HTTP 200 OK` with payload:
    ```json
    {
      "success": false,
      "blocked": true,
      "reason": "BLACKOUT_ACTIVE",
      "message": "DNS protection cannot be disabled between 23:00 and 06:00 (Mandatory Blackout)."
    }
    ```
  - **Zero Backdoor Guarantee:** There is no master passcode, countdown timer, or API parameter that can disable DNS filtering during Blackout.

### 5.2 Focus Quarantine Subsystem (`quarantine_manager.py`)

- **Targets:** Restricts either a `DOMAIN` (intercepted by the local DNS resolver with authoritative `NXDOMAIN`) or an `APP` (tracked via activity monitor).
- **Durations:** Configurable between 1 and 1,440 minutes (24 hours).
- **Cancellation Protection (`DELETE /api/v1/quarantine/{id}`):**
  - If Strict Mode is unlocked: Quarantine is cancelled immediately.
  - If Strict Mode is active: Returns `HTTP 403 Forbidden` (`"Strict Mode Active: Emergency unlock countdown required to cancel active quarantine"`).
  - Idempotent: Attempting to cancel an already expired or inactive quarantine returns `200 OK`.

### 5.3 Cryptographic Strict Mode (`strict_mode.py`)

Strict Mode enforces delayed gratification before security configurations can be weakened:
- **Hashing Algorithm:** PBKDF2-HMAC-SHA256 (`hashlib.pbkdf2_hmac`).
- **Iterations:** 100,000 rounds.
- **Salt:** 16-byte cryptographically secure hex salt generated via `secrets.token_hex(16)`.
- **Verification:** Constant-time hash comparison via `secrets.compare_digest`.
- **Emergency Friction Protocol:**
  1. **Lock Active:** Strict Mode locks settings, quarantine cancellation, and DNS disablement.
  2. **15-Minute Cooldown:** User must submit passcode to start the emergency countdown (`POST /api/v1/quarantine/strict-mode/emergency-countdown`). Requires a strict 15-minute wait (`STRICT_MODE_COUNTDOWN_MINUTES = 15`).
  3. **10-Minute Temporary Window:** Upon countdown expiration, user calls `/emergency-unlock` to activate a temporary 10-minute modification window (`STRICT_MODE_TEMPORARY_WINDOW_MINUTES = 10`).
  4. **Emergency Cancel:** User can call `/emergency-cancel` at any point during the countdown to abort the unlock attempt and re-arm protection.
  5. **Disabling Strict Mode:** Can only be called while inside the temporary 10-minute modification window.

### 5.4 30-Day Domain Change Queue (`domain_queue.py`)

To prevent impulsive whitelisting of addictive domains, Lemon enforces an asymmetric modification policy:
- **Hardening Rules (Immediate):**
  Adding a domain to the BLOCK list (`POST /api/v1/dns/rules` with `rule_type="BLOCK"`) takes effect immediately. (Requires authorization passcode `150805`).
- **Weakening Rules (30-Day Delay Queue):**
  - Removing a blocked domain (`DELETE /api/v1/dns/rules/{id}`) or adding an allowed domain (`POST /api/v1/dns/rules` with `rule_type="ALLOW"`) is placed into the `domain_change_requests` table with `status="PENDING"`.
  - Enforces a mandatory **30-day delay** (`THIRTY_DAY_DELAY_SECONDS = 2,592,000 seconds`).
  - While pending, the domain remains **strictly blocked**.
  - A user can cancel the pending request at any time (`POST /api/v1/dns/requests/{id}/cancel`), locking the block back in place.
  - Matured requests are automatically committed to the database upon expiration via `apply_matured_requests()`.

### 5.5 Monotonic Anti-Clock-Tampering Engine (`security.py`)

To prevent users from bypassing quarantines, the 30-day queue, or Blackout by changing the Windows system clock:
- `TimeAuthority` samples `time.time()` (wall clock) against `time.monotonic()` (system uptime timer).
- If the wall clock jumps backward by more than 5.0 seconds, the monotonic clock delta is automatically applied to the last valid wall timestamp, neutralizing system clock rollbacks.

---

## 6. Cherry Historical Day Reconstruction & Keyset Pagination Protocol

Lemon integrates directly with **Cherry** (`127.0.0.7`), the Fruit ecosystem's personal journal and task management app, allowing Cherry to reconstruct complete, auditable timelines of desktop activity.

### 6.1 Drift-Free Keyset Cursor Pagination Protocol

To prevent skipped records or duplicates caused by concurrent real-time event ingestion during historical queries, Lemon utilizes stable keyset pagination:
- **Cursor Tuple:** `(timestamp_utc: float, tiebreaker_id: Any)`
- **Wire Representation:** URL-safe base64-encoded JSON array:
  $$\text{cursor} = \text{base64url}(\text{json}([\text{timestamp\_utc}, \text{str}(\text{id})]))$$
  *Example:* `WzE3OTQ3NTYwMDAuMCwgIjEwNCJd` $\rightarrow$ `[1794756000.0, "104"]`
- **SQL Bounded Evaluation:**
  ```sql
  WHERE (timestamp_utc > :c_ts) OR (timestamp_utc = :c_ts AND id > :c_id)
  ORDER BY timestamp_utc ASC, id ASC
  LIMIT :limit + 1
  ```

### 6.2 Honest Activity Coverage Reporting (`analytics_service.py`)

To eliminate the **Cherry Ambiguity Problem** (distinguishing between true user inactivity vs. collector crashes or data retention purges), `GET /api/v1/activity/date/{YYYY-MM-DD}` returns an `ActivityCoverageInfo` metadata block:

| Field | Type | Description |
| :--- | :--- | :--- |
| `status` | `string` | `COMPLETE` (continuous observation), `PARTIAL` (gaps present), `UNKNOWN` (data purged/expired), `NOT_YET_COLLECTED` (future dates) |
| `retention_status` | `string` | `AVAILABLE`, `PARTIAL`, `EXPIRED`, `NOT_YET_COLLECTED` (measured against SQLite earliest timestamp) |
| `expected_span_seconds`| `float` | Exact seconds in day boundary (86,400s standard, 82,800s or 90,000s on DST transitions) |
| `total_observed_seconds`| `float` | Cumulative seconds active in sessions |
| `coverage_ratio` | `float` | Ratio of observed time to expected interval span ($0.0$ to $1.0$) |
| `gaps` | `array` | Telemetry gaps where no activity was logged for $\ge 300\text{s}$ (5 minutes), detailing `gap_start_utc`, `gap_end_utc`, and `gap_duration_seconds` |
| `collectors_available` | `array` | Distinct collector IDs that posted telemetry during this interval |

### 6.3 Standard 5-Step Cherry Reconstruction Sequence

```
[Cherry Journaling Client]
          |
          | 1. Query Day Summary & Midnight Boundaries
          |    GET /api/v1/activity/date/2026-11-15?timezone=Asia/Kolkata
          v
[Lemon API Gateway]
          |
          | 2. Inspect Coverage Status & Gaps
          |    Examine coverage.status, coverage.gaps, top_apps, top_domains
          v
[Cherry Journaling Client]
          |
          | 3. Stream Continuous High-Level Sessions
          |    GET /api/v1/activity/sessions?start_utc=...&end_utc=...&limit=50
          |    (Follow next_cursor until has_more == false)
          v
[Lemon API Gateway]
          |
          | 4. Stream Detailed Timestamped Raw Events (Optional Deep Inspection)
          |    GET /api/v1/activity/events?start_utc=...&end_utc=...&limit=100
          |    (Follow next_cursor until has_more == false)
          v
[Cherry Journaling Client]
          |
          | 5. Validate Health & Retention Bounds
          |    GET /api/v1/system/collectors
          |    GET /api/v1/system/retention
          v
[Complete Desktop Activity Correlated with Cherry Focus Sessions]
```

---

## 7. Storage Architecture: SQLite WAL Mode & MongoDB Dual Integration

Lemon operates a hybrid persistence architecture: an ultra-fast local SQLite database in WAL mode for sub-millisecond local reads/writes, paired with dual-write replication to the centralized Fruit MongoDB instance.

### 7.1 SQLite WAL Engine Configuration (`database.py`)

- **Database File:** `server/storage/lemon.db`
- **Driver:** `SQLAlchemy 2.0` with `aiosqlite` asynchronous engine.
- **SQLite Performance Pragmas:**
  ```sql
  PRAGMA journal_mode = WAL;
  PRAGMA synchronous = NORMAL;
  PRAGMA foreign_keys = ON;
  PRAGMA busy_timeout = 5000;
  ```

### 7.2 Relational Schema Definitions (`db_models.py`)

```mermaid
erDiagram
    SettingsModel {
        string key PK
        text value
        float updated_at
    }
    RawEventModel {
        int id PK
        string device_id
        string platform
        string collector
        string event_type
        float timestamp_utc
        string app_name
        string process_name
        string window_title
        text url
        string tab_title
        string virtual_desktop
        text raw_payload
    }
    ActivitySessionModel {
        string id PK
        string device_id
        string platform
        string collector
        string app_name
        string process_name
        string window_title
        string browser_name
        string domain
        text normalized_url
        string tab_title
        float start_utc
        float end_utc
        float duration_seconds
        float active_seconds
        float passive_seconds
        float idle_seconds
        string virtual_desktop
        string category
        boolean is_closed
        string termination_reason
    }
    DomainRuleModel {
        int id PK
        string domain UK
        string rule_type
        boolean is_enabled
        string source
        float created_at
        float updated_at
    }
    DnsQueryLogModel {
        int id PK
        float timestamp_utc
        string domain
        string query_type
        string decision
        string reason
        string client_ip
    }
    QuarantineRecordModel {
        int id PK
        string target_type
        string target_value
        int duration_minutes
        float started_at_utc
        float expires_at_utc
        boolean is_active
        string reason
    }
    DomainChangeRequestModel {
        int id PK
        string domain
        string operation
        string status
        float created_at_utc
        float effective_at_utc
        string created_timezone
        float resolved_at_utc
    }
    StrictModeModel {
        int id PK
        boolean is_enabled
        string passcode_hash
        string passcode_salt
        int unlock_delay_minutes
        float unlock_request_timestamp
        float temporary_unlock_until
        float updated_at
    }
```

### 7.3 Multi-Index Strategy

| Table | Index Name | Indexed Columns | Optimization Purpose |
| :--- | :--- | :--- | :--- |
| `raw_events` | `idx_raw_events_ts_id` | `timestamp_utc ASC, id ASC` | Drift-free Keyset Pagination (`GET /events`) |
| `raw_events` | `idx_raw_events_timestamp_type` | `timestamp_utc, event_type` | Event filtering by category and range |
| `raw_events` | `idx_raw_events_collector_ts` | `collector, timestamp_utc` | Collector health and gap analysis |
| `activity_sessions` | `idx_sessions_start_id` | `start_utc ASC, id ASC` | Keyset Pagination (`GET /sessions`) |
| `activity_sessions` | `idx_sessions_start_end` | `start_utc, end_utc` | Timezone-bounded summary aggregation |
| `activity_sessions` | `idx_sessions_app_start` | `app_name, start_utc` | Application ranking and focus streaks |
| `activity_sessions` | `idx_sessions_domain_start`| `domain, start_utc` | Top website and route analytics |
| `dns_queries` | `idx_dns_queries_time_decision`| `timestamp_utc, decision` | Real-time query log telemetry |

### 7.4 Central MongoDB Ecosystem Connection (`mongo.py`)

Conforming to Section 2 of `Fruits.md`, Lemon connects to the centralized MongoDB instance:
- **Connection URI:** `mongodb://127.0.0.1:10000/lemon`
- **Driver:** `motor.motor_asyncio.AsyncIOMotorClient`
- **Dual-Replication Collections:**
  - `lemon.raw_events`
  - `lemon.activity_sessions`
  - `lemon.domain_rules`
  - `lemon.domain_change_requests`
  - `lemon.dns_queries`
  - `lemon.settings`
- **Auto-Indexed Keys:** `domain_rules.domain` (unique), `activity_sessions.start_utc` (-1), `raw_events.timestamp_utc` (-1).

---

## 8. Web Client Architecture, UI/UX & Design System

The Lemon Web Client (`client/`) is an ultra-fast, minimal 2-tab single-page dashboard built with React 18, TypeScript, Vite, and Tailwind CSS.

### 8.1 Core Views & Routing

Configured in `client/src/App.tsx`:
- **Route 1: Activity View (`/`):**
  - Metric Strip: Screen Time (Foreground focus), Focus Time (Productive workspace & focus ratio percentage), Longest Focus Streak, and Context Shifts.
  - 24-Hour Focus Rhythm Bar Chart: Interactive 24-column timeline showing focus distribution across hours of the day with live hover tooltips displaying exact minute breakdowns.
  - Interactive Tab Switcher: Seamless toggle between Applications and Browser Domains with icon rendering, duration bars, and expandable row pagination.
- **Route 2: DNS Shield View (`/dns`):**
  - Master Protection Switch: Toggle DNS protection on/off with Blackout warnings and Strict Mode locks.
  - Resolver Preset Selector: Dropdown selector for Shield Upstream (AdGuard Family, Cloudflare Security, Quad9, etc.) and Baseline Always-On Upstream.
  - Blocklist Management: Domain rule creation guarded by authorization passcode modal (`150805`).
  - 30-Day Queue Counter: Live ticking countdown timers (`format30DayCountdown`) displaying remaining days/hours/minutes/seconds for pending domain removals, with immediate "Cancel Removal" controls.
  - Live DNS Query Feed: Real-time table displaying recent domain queries, query type (`A`, `AAAA`), and decision (`ALLOW`, `BLOCK_THREAT`, `BLOCK_USER`).
- **Backward Compatibility Redirects:**
  Legacy routes (`/browser`, `/applications`, `/desktops`, `/shield`, `/control`, `/quarantine`, `/settings`, `/enforcement`) automatically redirect cleanly to `/` or `/dns`.

### 8.2 Design System & Component Hierarchy

- **Color Palette:** Sourced from the Fruit Ecosystem palette (`#F8F9F5` light background, `#121310` dark background, `#FBDB7B` lemon amber primary accent, glass refraction gradients).
- **Navigation Capsule (`Header.tsx`):** Floating capsule centered at the top of the viewport with an animated bounding-box slider tracking active link transitions.
- **Interactive Audio Feedback Subsystem (`sound.ts`):**
  - MP3 Sound Effects: `/sfx/scroll.mp3`, `/sfx/enter.mp3`, `/sfx/back.mp3`, `/sfx/failed.mp3`, `/sfx/notification.mp3`.
  - Web Audio Synthesizer Fallback: Built-in procedural audio generator creating gentle sine/triangle/sawtooth audio chirps and warning sweeps if audio assets are missing or unbuffered.
- **Live WebSocket Hook:** Connects to `ws://127.0.0.6:10000/api/v1/ws/live` to stream active application, window title, domain, session duration, and idle state updates every 1.5s.

---

## 9. Complete API Endpoint Catalog & Protocol Reference

All API routes are prefixed under `/api/v1` and bound to `127.0.0.6:10000` (and `https://api.lemon.jam/api/v1`).

### 9.1 System, Health & Retention

#### `GET /api/v1/system/health`
Returns service liveness, database status, DNS server status, and protection state.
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

#### `GET /api/v1/system/status`
Process, uptime, database size, and registered collectors.

#### `GET /api/v1/system/collectors`
Returns real-time health and connection state machine (`CONNECTED`, `STALE`, `IDLE_SUSPENDED`, `DISCONNECTED`) for all registered collectors.

#### `GET /api/v1/system/retention`
Exposes Lemon's tiered retention policies and the earliest available timestamps stored across tables in SQLite.

---

### 9.2 DNS Firewall & Upstream Management

#### `GET /api/v1/dns/status`
Returns real-time firewall status, active feed counts, and query metrics.

#### `POST /api/v1/dns/enable`
Enables DNS Shield, binds port 53, and sets Windows network adapter DNS to `127.0.0.6`.

#### `POST /api/v1/dns/disable`
Pauses DNS Shield.
- **Rejection 1:** If Blackout is active (23:00 to 06:00), rejected with `BLACKOUT_ACTIVE`.
- **Rejection 2:** If Strict Mode is locked, rejected with `STRICT_MODE_LOCKED`.
- **Success:** Sets Windows adapter to Always-On upstream (or DHCP if disabled).

#### `PUT /api/v1/dns/state`
Idempotent DNS state modifier. Body: `{"enabled": boolean}`. Validates Blackout, Quarantine, and Strict Mode.

#### `GET /api/v1/dns/upstreams`
Returns upstream resolver presets, active shield resolver, and baseline Always-On configuration.

#### `PUT /api/v1/dns/upstreams`
Updates upstream resolvers. Body:
```json
{
  "shield_upstream_id": "adguard_family",
  "shield_upstream_custom": null,
  "always_on_enabled": true,
  "always_on_upstream_id": "adguard_default",
  "always_on_upstream_custom": null
}
```

#### `GET /api/v1/dns/rules`
Lists custom user domain rules and pending 30-day removal timers.

#### `POST /api/v1/dns/rules`
Creates a domain rule. Body:
```json
{
  "domain": "distraction.com",
  "rule_type": "BLOCK",
  "passcode": "150805"
}
```
*Note:* Adding an `ALLOW` rule returns `HTTP 202 Accepted` and queues the rule for 30-day review.

#### `DELETE /api/v1/dns/rules/{rule_id}`
Deletes a rule. Deleting a `BLOCK` rule returns `HTTP 200 OK` with `queued: true` and a 30-day timer.

#### `GET /api/v1/dns/requests`
Lists pending 30-day domain change requests.

#### `POST /api/v1/dns/requests/{request_id}/cancel`
Cancels a pending 30-day removal request, keeping the domain blocked.

#### `GET /api/v1/dns/queries?limit=50`
Streams recent DNS query logs.

---

### 9.3 Activity Intelligence & Analytics

#### `POST /api/v1/activity/ingest`
Ingests single or batch native desktop activity events from `LemonCollector.cs` or `collector.py`.

#### `POST /api/v1/activity/browser-event`
Ingests browser tab focus, activation, and navigation events from the Chromium extension.

#### `POST /api/v1/activity/heartbeat`
Collector heartbeat signal transmitted every 30–60 seconds.

#### `GET /api/v1/activity/events`
Keyset-paginated raw event stream. Parameters: `start_utc`, `end_utc`, `event_type`, `collector`, `limit`, `cursor`.

#### `GET /api/v1/activity/sessions`
Keyset-paginated reconstructed continuous activity sessions with termination reasons (`NORMAL_TRANSITION`, `IDLE_TIMEOUT`, `SHUTDOWN`).

#### `GET /api/v1/activity/date/{YYYY-MM-DD}?timezone=Asia/Kolkata`
Timezone-aware day summary with honest coverage analysis, top apps, top domains, route patterns, and YouTube stats.

#### `GET /api/v1/activity/today` / `yesterday` / `week` / `month`
Convenience aggregation endpoints supporting IANA timezone parameters.

#### `WS /api/v1/ws/live`
WebSocket real-time activity and telemetry stream pushing active session snapshots every 1.5 seconds.

---

### 9.4 Quarantine & Strict Mode

#### `GET /api/v1/quarantine/status`
Lists active and past domain/application quarantines.

#### `POST /api/v1/quarantine`
Creates an immediate quarantine. Body: `{"target_type": "DOMAIN"|"APP", "target_value": "...", "duration_minutes": 60, "reason": "..."}`.

#### `DELETE /api/v1/quarantine/{quarantine_id}`
Cancels quarantine. Blocked with `HTTP 403 Forbidden` if Strict Mode is active.

#### `GET /api/v1/quarantine/strict-mode`
Returns Strict Mode lock status, countdown remaining seconds, and temporary unlock window remaining seconds.

#### `POST /api/v1/quarantine/strict-mode/enable`
Enables Strict Mode with PBKDF2 passcode (`{"passcode": "..."}`).

#### `POST /api/v1/quarantine/strict-mode/emergency-countdown`
Verifies passcode and initiates 15-minute emergency countdown.

#### `POST /api/v1/quarantine/strict-mode/emergency-unlock`
Activates 10-minute temporary modification window upon countdown maturity.

#### `POST /api/v1/quarantine/strict-mode/emergency-cancel`
Cancels emergency countdown to re-arm protection.

#### `POST /api/v1/quarantine/strict-mode/disable`
Disables Strict Mode completely (only permitted inside the active 10-minute temporary modification window).

---

## 10. Test Suites, Verification & Health Diagnostic Tooling

The Lemon backend maintains a dedicated test suite under `server/tests/` configured via `pytest.ini`.

### 10.1 Automated Test Inventory

| Test Module | Coverage & Verification Target |
| :--- | :--- |
| `test_api_endpoints.py` | Liveness, health checks, settings updates, and basic activity ingestion. |
| `test_blackout.py` | Boundary conditions across 23:00 and 06:00, overnight schedule rollover, and disable rejection. |
| `test_collector_health.py` | Native and Chromium collector state transitions, heartbeats, and MV3 `IDLE_SUSPENDED` state. |
| `test_coverage_and_timezones.py`| IANA timezone midnight-to-midnight boundary evaluation, DST transitions, and $\ge 300\text{s}$ gap detection. |
| `test_dns_desired_state.py` | `PUT /api/v1/dns/state` lifecycle, daytime disabling, Blackout rejection, and Strict Mode rejection. |
| `test_dns_engine.py` | 6-tier policy engine precedence, label walking, Punycode encoding, and blocklist matching. |
| `test_historical_events.py` | Drift-free Keyset cursor pagination (`timestamp_utc, id`) across raw event streams. |
| `test_historical_sessions.py` | Session reconstruction, split times, and completion reasons (`NORMAL_TRANSITION`, `IDLE_TIMEOUT`). |
| `test_normalizer.py` | Hierarchical recursive path generalization (divergence discovery) and tab title 300s persistence. |
| `test_quarantine_cancellation.py`| Quarantine deletion lifecycle, idempotency, and Strict Mode `403 Forbidden` enforcement. |
| `test_quarantine_strict.py` | PBKDF2-HMAC-SHA256 passcode hashing, verification, and countdown timers. |
| `test_retention.py` | Tiered retention guarantees and earliest timestamp queries. |

### 10.2 Live Integration Script (`server/scratch/verify_live_cherry_api.py`)

A comprehensive verification script that runs against a live Lemon instance at `http://127.0.0.6:10000`, validating:
1. System health and component responsiveness.
2. Collector heartbeats and registry status.
3. Realistic day activity ingestion for 2026-11-15 (Asia/Kolkata).
4. Cherry 5-step reconstruction workflow: summary querying, keyset session streaming, raw event streaming, collector inspection, and retention validation.

---

## 11. Configuration Files, Paths & Low-Level File Index

### 11.1 Directory Tree Index

```
Basket/fruits/lemon/
├── LEMON_AUDIT.md                       <-- Authoritative Technical Audit (This File)
├── Lemon API.md                         <-- Public API Specification & Cherry Integration Guide
├── .gitignore                           <-- Git exclusion configuration
│
├── client/                              <-- Web Client Frontend (React 18 + Vite)
│   ├── package.json                     <-- Dependencies (React 18, Tailwind, Lucide, React Router)
│   ├── vite.config.ts                   <-- Vite server (Port 5080, proxy /api to 127.0.0.6:10000)
│   ├── tailwind.config.ts               <-- Theme colors, typography, glass refraction styles
│   ├── index.html                       <-- HTML entry point
│   ├── public/
│   │   ├── lemon-icon.png               <-- Brand icon
│   │   ├── sfx/                         <-- Tactile UI audio assets (scroll, enter, back, failed)
│   │   └── icons/apps/                  <-- Dynamically extracted Windows application icons
│   └── src/
│       ├── App.tsx                      <-- Router & 2-tab architecture (ActivityView & ShieldView)
│       ├── main.tsx                     <-- React DOM bootstrap
│       ├── components/
│       │   ├── layout/                  <-- Header, PageShell, DirectionalPageTransition
│       │   └── ui/                      <-- AppIcon, CustomSelect, ErrorBoundary, ThemeProvider
│       ├── hooks/                       <-- useKeyboardNav
│       ├── lib/
│       │   ├── api.ts                   <-- Full REST API fetch wrapper
│       │   └── sound.ts                 <-- Sound effects subsystem & Web Audio synthesizer
│       └── pages/
│           ├── ActivityView.tsx         <-- 24h timeline rhythm, metrics strip, app/browser lists
│           └── ShieldView.tsx           <-- DNS switch, Upstream selector, 30-day queue, query log
│
├── collector/                           <-- Native Desktop Activity Collectors
│   ├── LemonCollector.cs                <-- High-performance C# Win32 background collector
│   ├── lemon-collector.exe              <-- Compiled native binary executable
│   └── collector.py                     <-- Companion Python Win32 ctypes activity monitor
│
├── extension/                           <-- Chromium Browser Extension (Manifest V3)
│   ├── manifest.json                    <-- Extension permissions (tabs, windows, <all_urls>)
│   ├── background.js                    <-- Service worker capturing tab switches and URLs
│   ├── popup.html                       <-- Extension status popup
│   └── popup.js                         <-- Live connection check with 127.0.0.6:10000
│
├── server/                              <-- Core Backend Engine (Python FastAPI)
│   ├── requirements.txt                 <-- FastAPI, Uvicorn, SQLAlchemy, aiosqlite, dnspython, motor
│   ├── pytest.ini                       <-- Pytest test runner settings
│   ├── run.py                           <-- Direct startup script (Default: 127.0.0.6:10000)
│   ├── run.bat                          <-- Windows batch runner invoking Basket virtualenv
│   ├── storage/
│   │   ├── lemon.db                     <-- SQLite database file (WAL mode)
│   │   └── icons/                       <-- Extracted application icon disk cache
│   ├── data/
│   │   └── blocklists/                  <-- Threat, adult, and adblock domain text feeds
│   ├── app/
│   │   ├── main.py                      <-- FastAPI lifespan startup, CORS, router mounts
│   │   ├── core/
│   │   │   ├── config.py                <-- Pydantic BaseSettings (Ports, timers, retentions)
│   │   │   ├── database.py              <-- SQLite async engine, WAL pragmas, sessionmaker
│   │   │   ├── mongo.py                 <-- Motor MongoDB manager for Basket connection
│   │   │   ├── pagination.py            <-- Base64 Keyset cursor encode/decode functions
│   │   │   └── security.py              <-- PBKDF2 hashing & Monotonic TimeAuthority
│   │   ├── models/
│   │   │   ├── db_models.py             <-- SQLAlchemy declarative ORM models
│   │   │   └── schema.py                <-- Pydantic request/response schemas
│   │   ├── routes/
│   │   │   ├── system.py                <-- /health, /status, /collectors, /retention
│   │   │   ├── dns.py                   <-- /status, /enable, /disable, /state, /rules, /upstreams
│   │   │   ├── activity.py              <-- /ingest, /events, /sessions, /date, summaries
│   │   │   ├── quarantine.py            <-- /quarantine, /strict-mode endpoints
│   │   │   ├── settings.py              <-- /settings, /integrity-check, /cleanup
│   │   │   └── websocket.py             <-- /ws/live active streaming socket
│   │   └── services/
│   │       ├── activity_service.py      <-- Ingestion state machine & session reconstruction
│   │       ├── analytics_service.py     <-- Date aggregations & honest coverage engine
│   │       ├── blackout_manager.py      <-- 23:00 to 06:00 mandatory firewall schedule
│   │       ├── collector_tracker.py     <-- Collector health registry & state machine
│   │       ├── dns_engine.py            <-- Domain policy engine & HaGeZi feed loader
│   │       ├── dns_server.py            <-- Asynchronous RFC 1035 UDP/TCP DNS listener
│   │       ├── dns_windows.py           <-- PowerShell Windows network adapter DNS enforcer
│   │       ├── domain_queue.py          <-- 30-day delayed change queue manager
│   │       ├── icon_service.py          <-- Deep Windows executable locator & icon extractor
│   │       ├── normalizer.py            <-- Hierarchical URL normalizer & title persistence
│   │       ├── quarantine_manager.py    <-- Timed domain and application restrictions
│   │       ├── strict_mode.py           <-- PBKDF2 lock & 15-minute emergency friction
│   │       └── upstream_manager.py      <-- Dual-resolver switcher (Shield vs Always-On)
│   └── tests/                           <-- Complete automated test suite
│       ├── conftest.py                  <-- Async test fixtures & in-memory databases
│       ├── test_api_endpoints.py
│       ├── test_blackout.py
│       ├── test_collector_health.py
│       ├── test_coverage_and_timezones.py
│       ├── test_dns_desired_state.py
│       ├── test_dns_engine.py
│       ├── test_historical_events.py
│       ├── test_historical_sessions.py
│       ├── test_normalizer.py
│       ├── test_quarantine_cancellation.py
│       ├── test_quarantine_strict.py
│       └── test_retention.py
```

---

## 12. Conclusion & Operational Summary

Lemon Desktop is a completely autonomous, secure, and self-contained subsystem within the Fruit ecosystem. By combining local Win32 desktop telemetry, RFC 1035 packet filtering, cryptographic behavioral friction, and dual-database persistence, it delivers high-performance activity intelligence and uncompromised digital self-control without relying on any external cloud infrastructure.
