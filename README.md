<div align="center">

  <img src="client/public/lemon-icon.svg" alt="Lemon Logo" width="92" height="110" />

  # Lemon

  **Sovereign, Android-First Self-Control Engine, Parallel Multi-DNS Firewall & YouTube Shorts Blocker with Tailscale MongoDB Sync**

  *Sister app to **Cherry** in the **Basket / Fruits** suite.*  
  Enforces zero-latency app & site snapping, parallel multi-DNS block-wins filtering, permanently locked **11:00 PM – 6:00 AM** Night Lock, live-verified SafeSearch & YouTube Restricted Mode, and dual app/browser YouTube Shorts blocking on Android—backed by a **passive sync-only** FastAPI + MongoDB server over Tailscale.

  <p align="center">
    <img src="https://img.shields.io/badge/Version-2.6.0%20(vc10)-FACC15?style=for-the-badge" alt="Version 2.6.0" />
    <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029--35)-3DDC84?style=for-the-badge&logo=android" alt="Android 10+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=for-the-badge&logo=kotlin" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Room-SQLite%20v10-FFA000?style=for-the-badge" alt="Room v10" />
    <img src="https://img.shields.io/badge/FastAPI-Sync--Only-009688?style=for-the-badge&logo=fastapi" alt="FastAPI" />
    <img src="https://img.shields.io/badge/MongoDB-Motor%20Async-47A248?style=for-the-badge&logo=mongodb" alt="MongoDB" />
    <img src="https://img.shields.io/badge/Tests-35%20Android%20%2B%203%20Server-16A34A?style=for-the-badge" alt="Tests Passing" />
  </p>

  <p align="center">
    <a href="#table-of-contents">Contents</a> •
    <a href="#1-system-architecture">Architecture</a> •
    <a href="#2-core-engines--how-every-feature-works">Core Engines</a> •
    <a href="#3-data-layer--sync-protocol">Data & Sync</a> •
    <a href="#4-tech-stack--tools-used">Tech Stack</a> •
    <a href="#5-design-system-cherry-parity">Design System</a> •
    <a href="#6-build-run--testing">Build & Test</a> •
    <a href="#7-troubleshooting">Troubleshooting</a>
  </p>

</div>

---

## Table of Contents

1. [System Architecture](#1-system-architecture)
2. [Core Engines & How Every Feature Works](#2-core-engines--how-every-feature-works)
   - [2.1 Snap — Zero-Latency App Interception](#21-snap--zero-latency-app-interception)
   - [2.2 Snap — DNS-Only Site Blocking & 30-Day Queue](#22-snap--dns-only-site-blocking--30-day-queue)
   - [2.3 Local DNS Firewall & Parallel Multi-DNS Consensus](#23-local-dns-firewall--parallel-multi-dns-consensus)
   - [2.4 Mandatory Forever-Set Night Lock (`11:00 PM – 6:00 AM`) & Policy Priority](#24-mandatory-forever-set-night-lock-1100-pm--600-am--policy-priority)
   - [2.5 SafeSearch & YouTube Restricted Mode (Live VIP Refresh)](#25-safesearch--youtube-restricted-mode-live-vip-refresh)
   - [2.6 YouTube Shorts Blocker (Native App + 9 Browser Families)](#26-youtube-shorts-blocker-native-app--9-browser-families)
   - [2.7 HaGeZi Blocklists (No Wi-Fi Restriction)](#27-hagezi-blocklists-no-wi-fi-restriction)
   - [2.8 Tailscale VPN Control & One-Tap Sync-Restore](#28-tailscale-vpn-control--one-tap-sync-restore)
   - [2.9 Cherry-Parity Biometric Lock Screen & Strict Mode](#29-cherry-parity-biometric-lock-screen--strict-mode)
   - [2.10 Real App, Site & DNS Icons (Offline-Resilient Caching)](#210-real-app-site--dns-icons-offline-resilient-caching)
   - [2.11 Lossless Performance Engineering](#211-lossless-performance-engineering)
3. [Data Layer & Sync Protocol](#3-data-layer--sync-protocol)
   - [3.1 Room SQLite Schema (`v10`) & Migration History](#31-room-sqlite-schema-v10--migration-history)
   - [3.2 MongoDB Passive Sync Server & LWW Protocol](#32-mongodb-passive-sync-server--lww-protocol)
   - [3.3 REST API Reference](#33-rest-api-reference)
4. [Tech Stack & Tools Used](#4-tech-stack--tools-used)
5. [Design System (Cherry Parity)](#5-design-system-cherry-parity)
6. [Complete Repository Layout](#6-complete-repository-layout)
7. [Build, Run & Testing](#7-build-run--testing)
8. [Security & Privacy Model](#8-security--privacy-model)
9. [Troubleshooting & Android Constraints](#9-troubleshooting--android-constraints)

---

## 1. System Architecture

Lemon enforces **everything on Android** and enforces **nothing on desktop**. The Windows host runs FastAPI purely as a **passive MongoDB backup & sync server** (`SYNC_ONLY_MODE=True`, `ENABLE_DESKTOP_ENFORCEMENT=False`) reachable exclusively over your Tailscale tailnet. The legacy web frontend (`client/`) remains accessible only as a read-only retired status page.

```mermaid
flowchart TB
    subgraph PHONE["Android Device (Samsung Galaxy A15 5G / Android 10+)"]
        UI["Jetpack Compose UI\nSnapScreen · DnsScreen · SettingsScreen\nHost Grotesk + Azeret Mono"]
        LOCK["MainActivity Lock Gate\nBiometricPrompt + 5m Cooldown"]
        VM["MainViewModel\nStateFlow UDF (No 1Hz Root Ticks)"]
        ROOM["Room SQLite v10\ncoconut_snap.db"]
        A11Y["SnapAccessibilityService\nApp Interception + YT Shorts Blocker"]
        VPN["CoconutVpnService (DNS-only TUN)\n10.255.0.1/32 → 10.255.0.2:53\nfd00::1/128 → fd00::2:53"]
        POLICY["LemonPolicyCoordinator\nQUARANTINE → NIGHT → FOCUS → FREE_TIME"]
        SYNC["SyncManager + SyncClient + SyncWorker\nOutbox Queue + OkHttp HTTPS"]
        TSCTL["TailscaleController\ncom.tailscale.ipn.IPNReceiver"]
        TSAPP["Official Tailscale Android App\n(com.tailscale.ipn)"]

        LOCK --> UI
        UI --> VM
        VM --> ROOM
        VM --> POLICY
        VM --> TSCTL
        TSCTL -. "CONNECT_VPN / DISCONNECT_VPN" .-> TSAPP
        POLICY --> VPN
        POLICY --> A11Y
        ROOM --> A11Y
        ROOM --> VPN
        ROOM --> SYNC
    end

    subgraph NET["Network Layer"]
        PHYS["Physical Network\n(Wi-Fi / 4G / 5G · NOT_VPN)"]
        TAILNET["Tailscale WireGuard Tailnet\nleopard.tail067772.ts.net:8442"]
    end

    subgraph UPSTREAM["External DNS & Feeds"]
        DNS_UP["Multi-DNS Upstreams (Parallel)\nQuad9 · Cloudflare · AdGuard · CleanBrowsing · Custom"]
        HAGEZI["HaGeZi GitHub Raw Feeds\ntif.mini · nsfw · pro.mini"]
        FAVICONS["Favicon Providers\nGoogle S2 → DuckDuckGo → /favicon.ico"]
    end

    subgraph PC["Passive Sync Host (Windows · ZERO Desktop Enforcement)"]
        NGINX["Nginx Reverse Proxy\n127.0.0.1:9002\n(tailscale serve --https=8442)"]
        API["FastAPI Sync Server\n127.0.0.6:10000\nSYNC_ONLY_MODE = True"]
        MONGO["MongoDB (Basket Suite)\n127.0.0.1:10000/lemon"]
        WEB["client/ (Retired Status Page)"]

        NGINX --> API --> MONGO
    end

    VPN -- "UDP/TCP 53 (Non-VPN Bound)" --> PHYS --> DNS_UP
    UI -- "HTTPS (Any Network)" --> HAGEZI
    UI -- "Icon Fetch (Memory + Disk Cache)" --> FAVICONS
    TSAPP -- "WireGuard Encrypted" --> TAILNET --> NGINX
    SYNC -- "POST /api/sync" --> TSAPP
```

> **Hard Architectural Boundary:** `server/app/main.py` checks `DESKTOP_ENFORCEMENT = bool(settings.ENABLE_DESKTOP_ENFORCEMENT and not settings.SYNC_ONLY_MODE)`. In default sync-only mode, `dns_server.py`, `dns_windows.py`, `collector.py`, and Win32 firewall/adapter routes are **never imported or started**.

---

## 2. Core Engines & How Every Feature Works

### 2.1 Snap — Zero-Latency App Interception

Implemented in [`SnapAccessibilityService.kt`](android-client/app/src/main/java/com/coconut/service/SnapAccessibilityService.kt), [`SafePackageHelper.kt`](android-client/app/src/main/java/com/coconut/core/SafePackageHelper.kt), and [`PackageReconcileReceiver.kt`](android-client/app/src/main/java/com/coconut/policy/PackageReconcileReceiver.kt):

1. **Continuous In-Memory Mirror:** On `onServiceConnected()`, a coroutine collects `snappedAppDao().observeAll()` into a thread-safe `ConcurrentHashMap.newKeySet<String>()` so foreground checks are O(1) with zero DB I/O on the main thread.
2. **Two-Step Snap Confirmation:** Before snapping an app, `MainViewModel.startSnapProcess()` checks `SafePackageHelper.isProtectedPackage()` (protects dialers, launchers, IMEs, Android Settings, and Lemon itself), prompts biometric auth via `BiometricHelper`, and requires typing exact uppercase **`SNAP`**.
3. **Instant Dismissal:** On `TYPE_WINDOW_STATE_CHANGED` / `TYPE_WINDOWS_CHANGED`:
   - If `eventPackage` is in `snappedPackages` or `QuarantineManager.isAppQuarantined(pkg)`:
   - Debounces duplicate launch events within `300 ms`.
   - Calls `performGlobalAction(GLOBAL_ACTION_HOME)` with **0 ms artificial delay**.
   - Posts a rate-limited silent notification (`10 s` cooldown per package).
   - Only if `GLOBAL_ACTION_HOME` returns `false`, attaches a `TYPE_ACCESSIBILITY_OVERLAY` fallback using `overlay_blocked_app.xml` (`Azeret Mono` bold).
4. **Reinstall Resilience:** `PackageReconcileReceiver` listens to `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `PACKAGE_ADDED`, `PACKAGE_REPLACED`, and `PACKAGE_REMOVED` to immediately reapply Snap rules if a snapped app is uninstalled and reinstalled.

### 2.2 Snap — DNS-Only Site Blocking & 30-Day Queue

Implemented in [`DomainPolicyEngine.kt`](android-client/app/src/main/java/com/coconut/dns/DomainPolicyEngine.kt), [`DomainQueueManager.kt`](android-client/app/src/main/java/com/coconut/dns/DomainQueueManager.kt), and [`SnapScreen.kt`](android-client/app/src/main/java/com/coconut/ui/screens/SnapScreen.kt):

- **Single & Bulk Entry:** Users can block/allow single domains or multi-line batches. Input passes through `DomainPolicyEngine.normalizeDomain()` (strips schemes, paths, ports, leading `www.`/`*.`, trailing dots) and `isValidDomain()`.
- **DNS-Only Enforcement:** Blocked sites return synthetic RFC 1035 `NXDOMAIN` (`RCODE=3`) directly from `CoconutVpnService` on **both UDP and TCP port 53**—sites never resolve or load.
- **Anti-Impulse 30-Day Delay:** Adding a block rule takes effect immediately (after biometric confirmation), whereas **removing a block rule** or **adding an allow rule** queues a `DomainChangeRequestEntity` maturing at `createdAt + 30 days`. Pending requests sync to MongoDB (including cancellations!) and are auto-applied by `DomainQueueManager.applyMaturedRequests()` during schedule reconciles.
- **Clean UX:** 2-cell telemetry bar (`Apps` | `Sites`; `30d queue` summary cell removed from top bar), pending 30-day card only appears when non-empty, and the app filter uses **`All | Snapped`** (sliding pill turns **red** on `Snapped` and `Blocked`).

### 2.3 Local DNS Firewall & Parallel Multi-DNS Consensus

Implemented in [`CoconutVpnService.kt`](android-client/app/src/main/java/com/coconut/dns/CoconutVpnService.kt), [`DnsPacketParser.kt`](android-client/app/src/main/java/com/coconut/dns/DnsPacketParser.kt), [`DnsUpstreamResolver.kt`](android-client/app/src/main/java/com/coconut/dns/DnsUpstreamResolver.kt), and [`DnsCache.kt`](android-client/app/src/main/java/com/coconut/dns/DnsCache.kt).

- **Narrow DNS-Only TUN:** `VpnService.Builder` routes **only** virtual DNS endpoints (`10.255.0.2/32` and `fd00::2/128`), **never** `0.0.0.0/0` or `::/0`. Non-DNS traffic bypasses the tunnel completely for zero throughput/latency overhead.
- **Full UDP + TCP Port 53 Handling:** Parses IPv4 and IPv6 packets, validates/recomputes RFC 1035 / RFC 2460 / RFC 8200 checksums (including IPv6 pseudo-header UDP/TCP checksums), and runs RFC 7766 TCP DNS framing with periodic 10-second stale-session pruning.
- **Physical Network Binding:** Tracks `NET_CAPABILITY_INTERNET` + `NET_CAPABILITY_NOT_VPN` via `ConnectivityManager.NetworkCallback`. Every upstream socket/connection is bound to `activePhysicalNetwork` so upstream DNS never loops back into the TUN.
- **DoT Hostname Bootstrap Fix:** When a custom DoT server specifies a hostname without a separate IP, `resolveSingleServer()` bootstraps hostname resolution on the physical network instead of risking loopback.
- **Block-Wins Parallel Consensus (`fanoutExecutor = 16` threads, service `dnsExecutor = 8` threads):**
  - Queries **all enabled `FILTER` servers matching the active mode** (`FREE_TIME` vs `FOCUS_NIGHT` vs `ALWAYS`) simultaneously.
  - The instant **any** `FILTER` server returns a block signal (`NXDOMAIN`, `REFUSED`, `0.0.0.0`, `127.0.0.1`, `::`, `::1`), Lemon immediately cancels waiting and responds with synthetic `NXDOMAIN`.
  - Otherwise waits up to `2300 ms` and returns the fastest valid `ALLOW` response (and performs CNAME chain inspection against local rules!).
  - If all `FILTER` servers time out/fail, races enabled `FALLBACK` servers (`2600 ms` budget).
  - Final safety net: Android native `DnsResolver.rawQuery` on the physical network.
- **Seeded Presets (`DnsServerDefaults`):** Quad9 Security (`ALWAYS`), Cloudflare Security (`FREE_TIME`), AdGuard Default (`FREE_TIME`, off by default), AdGuard Family (`FOCUS_NIGHT`), CleanBrowsing Family (`FOCUS_NIGHT`). Plus custom typed DNS modal (`DnsServerModal.kt`) with auto-protocol detection (`https://` → DoH `:443`, `tls://` or hostname → DoT `:853`, IPv4/IPv6 → UDP `:53`).

```mermaid
flowchart TD
    Q["App DNS Query\n(UDP or TCP Port 53 → 10.255.0.2 / fd00::2)"] --> P["DnsPacketParser\nParse IPv4/IPv6 + Transport + QNAME/QTYPE"]
    P --> E{"DomainPolicyEngine\nAllowlist / User Block / HaGeZi"}
    E -- "BLOCK" --> NX1["Synthetic NXDOMAIN\n(RCODE=3, increment blockedCounter)"]
    E -- "ALLOW" --> SS{"SafeSearchEnforcer\n(effectiveSS || nightNow || effectiveYT || nightNow)"}
    SS -- "Match + QTYPE=1 (A)" --> VIP["Synthetic A Record\nOfficial SafeSearch VIP (TTL 60s)"]
    SS -- "Match + QTYPE=28 (AAAA) or 65 (HTTPS)" --> ND["Synthetic NOERROR / NODATA\n(Prevents IPv6 / SVCB Bypass)"]
    SS -- "No Match" --> C{"DnsCache (LRU 1024)"}
    C -- "HIT" --> RET["Rewrite TXID & Return Packet"]
    C -- "MISS" --> F["Parallel Fan-Out (16 Threads)\nAll Active FILTER Servers for Current Mode"]
    F -- "ANY returns NXDOMAIN / REFUSED / 0.0.0.0 / 127.0.0.1 / :: / ::1" --> NX2["Block-Wins Immediately!\nReturn NXDOMAIN"]
    F -- "No block within 2300ms + valid ALLOW" --> CN{"CNAME Chain Inspection\nvs Local PolicyEngine"}
    CN -- "CNAME Blocked" --> NX2
    CN -- "Clean" --> PUT["Store in DnsCache & Return"]
    F -- "All FILTER Failed" --> FB["Race FALLBACK Servers (2600ms)\n→ Native DnsResolver Safety Net"]
    FB --> PUT
```

### 2.4 Mandatory Forever-Set Night Lock (`11:00 PM – 6:00 AM`) & Policy Priority

Implemented in [`DnsScheduleManager.kt`](android-client/app/src/main/java/com/coconut/dns/DnsScheduleManager.kt), [`LemonPolicyCoordinator.kt`](android-client/app/src/main/java/com/coconut/policy/LemonPolicyCoordinator.kt), and [`FocusModeManager.kt`](android-client/app/src/main/java/com/coconut/policy/FocusModeManager.kt).

- **Permanently Immutable:** `NIGHT_LOCK_START_HOUR = 23`, `NIGHT_LOCK_START_MINUTE = 0`, `NIGHT_LOCK_END_HOUR = 6`, `NIGHT_LOCK_END_MINUTE = 0` (`"11:00 PM – 6:00 AM"`). No toggle switch and no `TimePickerDialog` exist in the UI.
- **Defense-in-Depth Against Drift:** `MIGRATION_9_10` resets `dns_schedule` row 1 to `(enabled=1, 23, 0, 6, 0)`; `DnsScheduleManager.getScheduleOrDefault()` self-heals altered DB rows; `SyncManager.applySnapshot()` ignores remote schedule overrides and enforces `23:00–06:00`; and `CoconutVpnService` + `SnapAccessibilityService` call `DnsScheduleManager.isInsidePermanentNightLock()` directly on their hot-paths so Doze/delayed exact alarms can never skip Night Lock.
- **Zero Focus → Night Loophole:** Strict precedence order guarantees that if Focus Mode starts at `10:30 PM` for `60m` and expires at `11:30 PM`, policy transitions seamlessly from `FOCUS` → `NIGHT` with **zero gap**:

```mermaid
stateDiagram-v2
    [*] --> FREE_TIME
    FREE_TIME --> FOCUS : User starts 25m / 45m / 1h Focus
    FOCUS --> FREE_TIME : Focus ends (outside 11 PM - 6 AM)
    FOCUS --> NIGHT : 11:00 PM reached OR Focus expires inside 11 PM - 6 AM
    FREE_TIME --> NIGHT : 11:00 PM reached
    NIGHT --> FREE_TIME : 6:00 AM reached (no Focus/Quarantine)
    FREE_TIME --> QUARANTINE : Quarantine started
    FOCUS --> QUARANTINE : Quarantine started
    NIGHT --> QUARANTINE : Quarantine started
    QUARANTINE --> NIGHT : Quarantine ends inside 11 PM - 6 AM
    QUARANTINE --> FREE_TIME : Quarantine ends outside 11 PM - 6 AM

    note right of NIGHT
        PERMANENTLY LOCKED (11:00 PM – 6:00 AM)
        • DNS Shield: Mandatory ON
        • Active DNS Pool: FOCUS_NIGHT + ALWAYS
        • SafeSearch: FORCED ON
        • YouTube Restricted: FORCED ON
        • YouTube Shorts Blocker: FORCED ON
    end note
```

### 2.5 SafeSearch & YouTube Restricted Mode (Live VIP Refresh)

Implemented in [`SafeSearchEnforcer.kt`](android-client/app/src/main/java/com/coconut/dns/SafeSearchEnforcer.kt):

| Service | Matched Hosts | Reference Hostname | Live-Verified IPv4 VIP |
| :--- | :--- | :--- | :--- |
| **Google SafeSearch** | `(www.\|m.\|images.\|encrypted.)?google.*` (incl. `.co.in`, `.co.uk`, etc.) | `forcesafesearch.google.com` | `216.239.38.120` |
| **YouTube Restricted** | `youtube.com`, `www.youtube.com`, `m.youtube.com`, `music.youtube.com`, `youtubei.googleapis.com`, `youtube.googleapis.com`, `www.youtube-nocookie.com` | `restrict.youtube.com` | `216.239.38.120` |
| **Bing Strict** | `bing.com`, `www.bing.com` | `strict.bing.com` | `150.171.27.16` |
| **DuckDuckGo Safe** | `duckduckgo.com`, `www.duckduckgo.com` | `safe.duckduckgo.com` | `20.207.72.188` |
| **Brave SafeSearch** | `search.brave.com` | `safesearch.brave.com` | `15.197.160.66` |

- **IPv6 & SVCB Bypass Prevention:** For enforced hosts, `QTYPE=1` (`A`) returns the VIP with `TTL=60s`, while `QTYPE=28` (`AAAA`) and `QTYPE=65` (`HTTPS`/`SVCB`) return `NOERROR/NODATA` so Chrome cannot bypass via IPv6 `ipv6hint` or QUIC hints.
- **Dynamic CDN Rotation Protection:** Whenever `ConnectivityManager.onAvailable()` fires for a physical network, `CoconutVpnService` calls `SafeSearchEnforcer.refreshLiveVips()` using `network.getAllByName(host)` (bypassing TUN) to update the `@Volatile` IPv4 VIPs in memory and flush `DnsCache`.
- **Direct Hot-Path Guarantee:** Both UDP and TCP handlers compute `effectiveSafeSearch || isNightLockActiveNow()` and `effectiveYoutubeRestricted || isNightLockActiveNow()`. Even if a stale toggle is `false` or an alarm was delayed, Night Lock, Focus Mode, and Quarantine always enforce SafeSearch & YouTube Restricted.
- **Browser Caveat:** Disable Chrome's built-in *"Use secure DNS"* (DoH) and Android *"Private DNS"* so browsers send DNS through Lemon's local TUN instead of bypassing it.

### 2.6 YouTube Shorts Blocker (Native App + 9 Browser Families)

Implemented in [`YouTubeShortsDetector.kt`](android-client/app/src/main/java/com/coconut/service/YouTubeShortsDetector.kt) inside [`SnapAccessibilityService.kt`](android-client/app/src/main/java/com/coconut/service/SnapAccessibilityService.kt) with [`snap_accessibility_service_config.xml`](android-client/app/src/main/res/xml/snap_accessibility_service_config.xml) (`canRetrieveWindowContent="true"`, `notificationTimeout="100"`).

> **Why DNS cannot block Shorts:** YouTube Shorts share `youtube.com` / `m.youtube.com` with regular long-form videos, and TLS encrypts the `/shorts/` HTTP path. Blocking Shorts reliably on Android requires `AccessibilityService` node inspection.

```mermaid
flowchart LR
    EV["AccessibilityEvent\n(WINDOW_STATE · WINDOW_CONTENT · VIEW_SCROLLED)"] --> PKG{"YouTube or Supported Browser?"}
    PKG -- "No" --> DROP["Instant Return (0 CPU)"]
    PKG -- "Yes" --> ON{"blockShorts toggle OR\nFocus / Night Lock / Quarantine?"}
    ON -- "No" --> DROP
    ON -- "Yes" --> DEB{"Debounce ≥ 220ms &\nBack Cooldown ≥ 650ms"}
    DEB -- "Skip" --> DROP
    DEB -- "Check" --> KIND{"Native YT or Browser?"}
    KIND -- "com.google.android.youtube" --> YT["Probe visible reel_* view IDs\n(reel_watch_fragment_root, reel_recycler,\nreel_player_page_container, reel_player_overlay_container,\nreel_vod_player_view, reel_player_underlay)\n+ pivot_bar 'Shorts' tab isSelected fallback"]
    KIND -- "Browser" --> BR["O(1) URL Bar View-ID Lookup\nRegex: (m.|www.)?youtube(-nocookie)?.com/shorts(/|?|#|$)"]
    YT -- "Detected" --> BACK["performGlobalAction(GLOBAL_ACTION_BACK)\n+ rate-limited notification (10s)"]
    BR -- "Detected" --> BACK
```

**Supported Browser URL Bar IDs:**
- **Chromium family** (`com.android.chrome`, `.beta`, `.dev`, `.canary`, `com.brave.browser`, `com.microsoft.emmx`, `com.vivaldi.browser`, `com.kiwibrowser.browser`): `*:id/url_bar`
- **Samsung Internet** (`com.sec.android.app.sbrowser`): `location_bar_edit_text`, `location_bar_display_text`
- **Firefox / Fenix / Focus** (`org.mozilla.firefox`, `.fenix`, `.focus`): `mozac_browser_toolbar_url_view`, `url_bar_title`, `display_url`
- **Opera / Mini / GX** (`com.opera.browser`, `com.opera.mini.native`, `com.opera.gx`): `url_field`
- **DuckDuckGo** (`com.duckduckgo.mobile.android`): `omnibarTextInput`

### 2.7 HaGeZi Blocklists (No Wi-Fi Restriction)

Implemented in [`BlocklistManager.kt`](android-client/app/src/main/java/com/coconut/dns/BlocklistManager.kt):
- **Feeds:**
  - `hagezi_threat_mini`: `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/tif.mini.txt` (malware, phishing, C2)
  - `hagezi_nsfw`: `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/nsfw.txt` (adult content)
  - `hagezi_pro_mini`: `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.mini.txt` (ads & trackers)
- **Bundled Offline Fallbacks:** `app/src/main/assets/{threat,adult,adblock}_blocklist.txt` ensure day-one protection before any download.
- **No Wi-Fi Gate:** `wifiOnly` defaults to `false` everywhere (`DnsConfigurationEntity`, `MIGRATION_9_10`, `BlocklistManager`, `MainViewModel`). Updates run over Wi-Fi **or** mobile data.
- **Streaming Atomic Swap:** Downloads to `*.tmp`, parses Adblock (`||domain^`), wildcard (`*.domain`), and hosts (`0.0.0.0 domain`) lines via `bufferedReader().useLines { ... }` (low peak RAM), enforces `parsedDomains.size >= 100` sanity check, then atomically replaces the active file.

### 2.8 Tailscale VPN Control & One-Tap Sync-Restore

Non-rooted Android strictly allows **one active `VpnService` per user profile**. Rather than forcing manual app switching, [`TailscaleController.kt`](android-client/app/src/main/java/com/coconut/sync/TailscaleController.kt) integrates with Tailscale's official exported `IPNReceiver` (`com.tailscale.ipn/com.tailscale.ipn.IPNReceiver`):

- `com.tailscale.ipn.CONNECT_VPN` (`FLAG_INCLUDE_STOPPED_PACKAGES`)
- `com.tailscale.ipn.DISCONNECT_VPN`

```mermaid
sequenceDiagram
    actor User
    participant Lemon as Lemon (MainViewModel)
    participant VPN as CoconutVpnService
    participant TS as Tailscale (com.tailscale.ipn)
    participant Sync as SyncManager / Tailnet :8442

    User->>Lemon: Tap "Sync & off" (or "Sync" when offline)
    Lemon->>TS: Broadcast com.tailscale.ipn.CONNECT_VPN
    TS->>VPN: Android triggers VpnService.onRevoke()
    VPN->>Lemon: State = REVOKED (quiet, no spam alert)
    loop Poll up to 12s (500ms interval)
        Lemon->>TS: Check TRANSPORT_VPN (not Lemon)
    end
    TS-->>Lemon: Tailscale connected!
    Lemon->>Sync: POST /api/sync (push outbox + pull snapshot)
    Sync-->>Lemon: Applied + fresh MongoDB snapshot
    Lemon->>TS: Broadcast com.tailscale.ipn.DISCONNECT_VPN
    Lemon->>VPN: CoconutVpnService.start() + reconcile("tailscale_sync_restore")
    VPN-->>User: "Synced & Lemon DNS restored"
```

**Alternative Future Paths for True Simultaneous Tailscale + DNS:**
1. **Network-level DNS in Tailscale Admin Console:** Add NextDNS (first-party) or self-hosted AdGuard Home with Split DNS for `.ts.net` so Tailscale stays on 24/7 (trade-off: replaces Lemon's on-device multi-DNS fan-out).
2. **Embedded userspace Tailscale (`tsnet` via `gomobile`):** Build a Go AAR using `tailscale.com/tsnet` (userspace dialer, **no second `VpnService`**) with `tailscale.com/net/netmon/androidbind` so Lemon routes `*.ts.net` directly inside the single VPN slot.

### 2.9 Cherry-Parity Biometric Lock Screen & Strict Mode

- **Lock Screen ([`MainActivity.kt`](android-client/app/src/main/java/com/coconut/MainActivity.kt) + [`CoconutApp.kt`](android-client/app/src/main/java/com/coconut/ui/CoconutApp.kt)):** Copied line-for-line from Cherry's lock state machine:
  - `onResume()` posts `requestFingerprintUnlock(force = false)` via `window.decorView.post`; `onWindowFocusChanged(true)` retries if prompt didn't attach.
  - `onStop()` (when `!isChangingConfigurations`) relocks immediately.
  - Checks `BIOMETRIC_STRONG`, falls back to `BIOMETRIC_WEAK`.
  - **5 failed attempts** or `ERROR_LOCKOUT` → **5-minute persistent cooldown** (`biometricLockoutUntilMs` in `lemon_sync_prefs`).
  - `ERROR_LOCKOUT_PERMANENT` → 5-minute cooldown + `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` phone PIN fallback.
  - Always displays the tappable **`Tap to unlock`** pill when not locked out, preventing One UI's transient `ERROR_CANCELED` from leaving a dead blank screen.
- **Strict Mode ([`StrictModeManager.kt`](android-client/app/src/main/java/com/coconut/security/StrictModeManager.kt)):** PBKDF2-HMAC-SHA256 passcode hashing (`100,000` iterations, 16-byte salt) with a 15-minute unlock countdown and 10-minute temporary window.

```mermaid
stateDiagram-v2
    [*] --> LOCKED : App cold start / onStop()
    LOCKED --> UNLOCKED : App lock disabled in Settings
    LOCKED --> PROMPTING : onResume() / onWindowFocusChanged(true) / Tap pill
    PROMPTING --> UNLOCKED : onAuthenticationSucceeded()
    PROMPTING --> LOCKED : ERROR_USER_CANCELED / ERROR_CANCELED (pill stays visible!)
    PROMPTING --> COOLDOWN_5M : 5 failed attempts OR ERROR_LOCKOUT
    PROMPTING --> PIN_FALLBACK : ERROR_LOCKOUT_PERMANENT (Android 11+)
    COOLDOWN_5M --> LOCKED : 5m timer expires (auto-clears & prompts)
    PIN_FALLBACK --> UNLOCKED : Device PIN/pattern verified
    UNLOCKED --> LOCKED : User leaves app (onStop)
```

### 2.10 Real App, Site & DNS Icons (Offline-Resilient Caching)

- **App Icons ([`AppIconCache.kt`](android-client/app/src/main/java/com/coconut/ui/AppIconCache.kt)):** Lock-free thread-safe `LruCache<String, ImageBitmap>(240)`, renders crisp `128×128` icons (skips re-scaling already small bitmaps), synchronous `get()` for 0-frame scroll rendering, `ContentScale.Crop` inside `38.dp` rounded tiles.
- **Site & DNS Server Favicons ([`SiteIconCache.kt`](android-client/app/src/main/java/com/coconut/ui/SiteIconCache.kt)):** `LruCache(160)` + persistent disk cache (`cacheDir/site_icons/<sha256-24>.png`) with 10-minute failure cooldown. Resolves via:
  1. `https://www.google.com/s2/favicons?domain=$host&sz=128`
  2. `https://icons.duckduckgo.com/ip3/$host.ico`
  3. `https://$host/favicon.ico`  
  Because Google S2 & DuckDuckGo serve icons from their own CDNs, **blocked sites still display their real favicons** even while Lemon's DNS Shield returns `NXDOMAIN` for the site itself.

### 2.11 Lossless Performance Engineering

| Bottleneck Removed | Engineering Fix | Result |
| :--- | :--- | :--- |
| Non-lazy `Column` composing 150–300 apps | Switched `SnapScreen` to virtualized `itemsIndexed` with stable keys (`packageName`, `"${ruleType}_${domain}"`) | Only ~8 visible rows compose; instant scroll & search |
| 1 Hz full-app recomposition from countdowns | Removed `focusRemainingSeconds` / `quarantineRemainingSeconds` from `MainUiState`; collected directly inside leaf composables | Zero idle recomposition of `SnapScreen`, `SettingsScreen`, `CoconutApp` |
| Lock contention on icon caches | Removed coroutine `Mutex` around thread-safe `LruCache` + synchronous initial read | 0-frame cached icon hits, zero coroutine stalls |
| `HorizontalPager` keeping offscreen pages hot | `beyondViewportPageCount = 0` | Lower RAM and frame time |
| Per-query DNS telemetry flooding main thread | `emitTelemetryThrottled()` (`≥ 500 ms` interval) + `dnsExecutor` raised from 4 → 8 threads | Smooth live latency pills without UI jank |
| Peak RAM spike during blocklist updates | Replaced `.readLines()` with streaming `bufferedReader().useLines { ... }` | Minimal GC pause even on large HaGeZi feeds |
| Network callback sync storms | Cherry's `activeVpnNetworks` transition guard + `15 s` foreground resume cooldown | Syncs once on real Tailscale connect |

---

## 3. Data Layer & Sync Protocol

### 3.1 Room SQLite Schema (`v10`) & Migration History

Database file: `coconut_snap.db` (pre-migration safety copies created automatically by `DatabaseBackupManager`).

```mermaid
erDiagram
    snapped_apps {
        TEXT packageName PK
        TEXT applicationName
        TEXT category
        INTEGER firstSnappedAt
        INTEGER lastAppliedAt
        TEXT desiredState
        TEXT actualState
        INTEGER uninstallBlocked
        TEXT installationState
        INTEGER lastVerifiedAt
        TEXT lastError
        INTEGER createdAt
        INTEGER updatedAt
    }
    domain_rules {
        TEXT domain PK
        TEXT ruleType
        INTEGER isEnabled
        TEXT source
        INTEGER createdAt
        INTEGER updatedAt
    }
    dns_servers {
        TEXT id PK
        TEXT name
        TEXT protocol
        TEXT endpoint
        TEXT primaryIp
        TEXT secondaryIp
        INTEGER port
        TEXT role
        TEXT scheduleMode
        INTEGER isEnabled
        INTEGER isPreset
        INTEGER sortOrder
        INTEGER createdAt
        INTEGER updatedAt
    }
    dns_configuration {
        INTEGER id PK
        INTEGER dnsEnabled
        INTEGER manualDnsEnabled
        INTEGER manualDnsConfirmed
        INTEGER blockThreats
        INTEGER blockAdultContent
        INTEGER blockAdsTrackers
        INTEGER autoUpdate
        INTEGER wifiOnly
        INTEGER dnsCacheEnabled
        INTEGER lastUpdateTimestamp
        TEXT primaryUpstream
        TEXT secondaryUpstream
        TEXT customUpstreamEndpoint
        TEXT upstreamProtocol
        INTEGER safeSearchEnabled
        INTEGER youtubeRestrictedEnabled
        INTEGER blockYoutubeShorts
    }
    dns_schedule {
        INTEGER id PK
        INTEGER enabled
        INTEGER startHour
        INTEGER startMinute
        INTEGER endHour
        INTEGER endMinute
        INTEGER lastEvaluatedAtEpochMillis
    }
    focus_state {
        INTEGER id PK
        INTEGER isActive
        INTEGER startedAtMs
        INTEGER endsAtMs
        INTEGER durationMinutes
        TEXT label
    }
    domain_change_requests {
        TEXT requestId PK
        TEXT normalizedDomain
        TEXT operation
        INTEGER createdAtEpochMillis
        INTEGER effectiveAtEpochMillis
        TEXT status
        TEXT createdTimeZoneId
        INTEGER lastEvaluatedAtEpochMillis
    }
    outbox_ops {
        TEXT opId PK
        TEXT entity
        TEXT recordId
        TEXT action
        TEXT fieldsJson
        TEXT editedAtIso
        TEXT status
        TEXT lastError
        INTEGER createdAtMs
    }
```

Additional local-only tables: `quarantine_state`, `strict_mode_config`, `blocklist_sources`, `app_category_overrides`, `device_policy_state`, `protection_configuration`, `security_audit_events`.

**Key Recent Migrations:**
- **`MIGRATION_6_7`:** Added `manualDnsEnabled`, `manualDnsConfirmed`, upstream fields, and `quarantine_state`.
- **`MIGRATION_7_8`:** Added `dns_servers` (seeded 5 defaults), `focus_state`, and `outbox_ops`.
- **`MIGRATION_8_9`:** Added `safeSearchEnabled`, `youtubeRestrictedEnabled`; forced `dns_schedule.enabled = 1`.
- **`MIGRATION_9_10`:** Added `blockYoutubeShorts`; set `wifiOnly = 0`; permanently reset `dns_schedule` row 1 to `(enabled=1, 23, 0, 6, 0)`.

### 3.2 MongoDB Passive Sync Server & LWW Protocol

Implemented in [`server/app/services/sync_service.py`](server/app/services/sync_service.py) (MongoDB URI `mongodb://127.0.0.1:10000/lemon`, Motor async driver):

- **Idempotent Replay:** Every client mutation writes an `OutboxOpEntity` with a unique `op_id`. Server records processed IDs in `sync_ops` with a unique index—retrying after a network drop returns `"duplicate"` without double-applying.
- **Field-Level Last-Write-Wins (LWW):** Stores naive UTC `field_timestamps` per field so concurrent edits on non-overlapping fields merge safely.
- **Delete-Wins Tombstones:** Deletions write `deleted_at` tombstones to defeat stale updates, while an explicitly newer `create` can re-snap / re-add a previously removed item.
- **Auto-Seed Backup:** First sync from an upgraded device automatically queues all local tables into `outbox_ops` (`hasSeededInitialBackup`), making a separate manual **Backup** button redundant (removed in `v2.4.0`).
- **Synced Collections (`ENTITY_SPECS`):** `snapped_apps`, `domain_rules`, `dns_servers`, `dns_schedule`, `dns_config` (incl. `safe_search_enabled`, `youtube_restricted_enabled`, `block_youtube_shorts`), `focus_state`, `domain_change_requests`, `strict_mode_config`.

### 3.3 REST API Reference

Served by FastAPI on `127.0.0.6:10000` → Nginx `127.0.0.1:9002` → `https://leopard.tail067772.ts.net:8442`:

| Method | Endpoint | Purpose |
| :--- | :--- | :--- |
| `GET` | `/api/system/health` | Health probe (`status`, `mode: "sync_only"`, `desktop_enforcement: false`, `database: "mongodb"`, `database_ok`) |
| `POST` | `/api/sync` | Idempotent batch outbox replay + full MongoDB snapshot restore (`SyncRequest` → `SyncResponse`) |
| `GET` | `/api/sync/snapshot` | Read-only dump of the authoritative MongoDB snapshot |
| `GET` | `/api/v1/system/health` | Legacy compatibility shim for retired web client |
| `GET` | `/` | Service metadata (`webapp: "retired"`, endpoint links) |

---

## 4. Tech Stack & Tools Used

| Layer | Technology / Tool | Version / Configuration |
| :--- | :--- | :--- |
| **Language & Runtime** | Kotlin, JDK 17 | Kotlin `2.0.21`, JVM Target `17` |
| **Android SDK** | AGP / Gradle | `compileSdk = 35`, `targetSdk = 35`, `minSdk = 29`, Gradle `8.11.1` |
| **UI Framework** | Jetpack Compose BOM | `2024.12.01` (`material3`, `material-icons-extended`, `HorizontalPager`) |
| **AndroidX Core** | `core-ktx` / `activity-compose` / `fragment-ktx` | `1.15.0` / `1.10.0` / `1.8.5` |
| **Lifecycle** | `viewmodel-ktx`, `runtime-ktx`, `viewmodel-compose` | `2.8.7` |
| **Persistence** | Room SQLite (`runtime`, `ktx`, `compiler` via `kapt`) | `2.6.1` (schema v10) |
| **Networking & Sync** | OkHttp, `kotlinx-serialization-json`, WorkManager | `4.12.0`, `1.7.3`, `2.9.1` |
| **Concurrency** | `kotlinx-coroutines-android` | `1.9.0` |
| **Security & Perf** | `androidx.biometric`, `profileinstaller`, R8/ProGuard | `1.1.0`, `1.3.1`, `isMinifyEnabled = true`, `isShrinkResources = true` |
| **Backend Server** | Python 3.10+, FastAPI, Uvicorn, Pydantic v2, Motor | Passive sync-only (`SYNC_ONLY_MODE=True`) |
| **Database (Server)** | MongoDB (Basket Suite) | `mongodb://127.0.0.1:10000/lemon` |
| **Reverse Proxy & VPN** | Nginx + Tailscale Serve | `:9002` → `127.0.0.6:10000`, Tailscale HTTPS `:8442` |
| **Testing** | JUnit 4, `sqlite-jdbc`, Pytest | `4.13.2`, `3.41.2.2`, 35 Android + 3 Server tests |
| **Visual Previews** | Headless Chrome (1:1 DPR renders at `1080×2340`) | `384×832 dp @ 2.8125x` (Samsung Galaxy A15 5G) |

---

## 5. Design System (Cherry Parity)

Lemon adopts **Cherry's** exact spacing, card hierarchy, shadows, spring pills, and telemetry bar, replacing Cherry's serif (`Newsreader`) with **`Azeret Mono`** for a sharper networking aesthetic:

| Token | Light Mode | Dark Mode | Usage |
| :--- | :--- | :--- | :--- |
| `bg` | `#FFFFFF` | `#121211` | Screen canvas |
| `surface` | `#FFFFFF` | `#1C1C1A` | `20.dp` rounded cards (single level, `1.dp` inset dividers) |
| `inputBg` / `surfaceElevated` | `#F7F7F7` | `#181816` / `#232320` | Inputs, segmented tracks, icon tiles |
| `accent` | `#FACC15` | `#FBDB7B` | Primary CTAs, active toggles |
| `danger` | `#DC2626` | `#FF5252` | Blocked sites, **`Snapped`** selector pill, destructive actions |
| `focusPurple` | `#7E22CE` | `#C084FC` | Permanent Night Lock badge & icon well |
| Lock Screen Canvas | `#FFF2B2` | `#32322F` | Cherry-parity full-bleed lock screen |
| Typography | `Host Grotesk` (UI/body/buttons, min `11.sp`) | `Azeret Mono` (wordmark `16.sp`, titles `24.sp`, lock `30.sp`, hosts/endpoints, `tnum` counters) | Strictly calibrated widths for 0 clipping at `384 dp` |
| Brand Vector | `Lemon.svg` → `ic_lemon_mark.xml` | `ic_launcher_foreground.xml` (`scale=0.649`) | Optically matches Cherry's `0.610` adaptive icon |
| Biometric Vector | `fingerprint.svg` → `ic_fingerprint.xml` | Custom theme-tinted `<vector>` | Lock Screen & Settings biometric row |
| Time Format | **12-Hour (`12H`)** | Everywhere | `11:00 PM – 6:00 AM`, no 24H wall-clock strings |

---

## 6. Complete Repository Layout

```text
lemon/
├── README.md                            # Complete technical guide (this file)
├── client/                              # Retired React/Vite webapp (status page only)
│   └── public/lemon-icon.svg            # Crisp vector Lemon logo
├── server/                              # Passive FastAPI + MongoDB sync server
│   ├── run.py                           # Entrypoint (--host 127.0.0.6 --port 10000)
│   ├── app/
│   │   ├── main.py                      # Lifespan gated by SYNC_ONLY_MODE
│   │   ├── core/config.py               # Settings, MONGO_URI, CORS_ORIGINS
│   │   ├── core/mongo.py                # Motor AsyncIOMotorClient + indexes
│   │   ├── models/sync_models.py        # Pydantic sync request/response contracts
│   │   ├── routes/sync.py               # /api/sync, /api/sync/snapshot, /api/system/health
│   │   └── services/sync_service.py     # Idempotent LWW + tombstone engine
│   └── tests/test_sync.py               # 3/3 sync protocol pytest suite
└── android-client/                      # Active Android client (v2.6.0, vc10)
    ├── gradle.properties                # OneDrive-safe (kotlin.incremental=false, in-process)
    ├── app/build.gradle.kts             # SDK 29–35, signing, R8, dependencies
    ├── app/proguard-rules.pro           # kotlinx.serialization, WorkManager, OkHttp rules
    ├── app/src/main/
    │   ├── AndroidManifest.xml          # Permissions, <queries> Tailscale/YT, services/receivers
    │   ├── res/drawable/
    │   │   ├── ic_lemon_mark.xml        # Vector Lemon.svg (in-app)
    │   │   ├── ic_launcher_foreground.xml # Vector adaptive foreground (scale 0.649)
    │   │   └── ic_fingerprint.xml       # Custom-tinted fingerprint.svg
    │   ├── res/xml/snap_accessibility_service_config.xml # canRetrieveWindowContent=true
    │   ├── res/layout/overlay_blocked_app.xml            # Fallback Snap overlay (Azeret Mono)
    │   └── java/com/coconut/
    │       ├── CoconutApplication.kt    # VPN-transition sync watcher + 15s resume cooldown
    │       ├── MainActivity.kt          # Cherry-parity biometric lock state machine
    │       ├── core/SafePackageHelper.kt
    │       ├── data/                    # AppDatabase (v10), DAOs, Entities, CoconutRepository
    │       ├── dns/                     # CoconutVpnService, DnsPacketParser, DnsUpstreamResolver,
    │       │                            # DnsCache, DnsScheduleManager, SafeSearchEnforcer,
    │       │                            # BlocklistManager, DomainPolicyEngine, DomainQueueManager
    │       ├── policy/                  # LemonPolicyCoordinator, FocusModeManager,
    │       │                            # QuarantineManager, LemonNotificationManager, receivers
    │       ├── security/                # AppLockManager, BiometricHelper, StrictModeManager
    │       ├── service/                 # SnapAccessibilityService, YouTubeShortsDetector
    │       ├── sync/                    # TailscaleController, SyncClient, SyncManager,
    │       │                            # SyncPreferences, SyncWorker
    │       └── ui/                      # CoconutApp, MainViewModel, AppIconCache, SiteIconCache,
    │                                    # theme/LemonParityTheme, components/CherryParityComponents,
    │                                    # screens/{SnapScreen,DnsScreen,DnsServerModal,SettingsScreen,SyncSettingsModal}
    └── app/src/test/java/com/coconut/   # 10 JUnit suites (35/35 passing)
```

---

## 7. Build, Run & Testing

### Android Release APK & Unit Tests
```powershell
cd android-client
.\gradlew.bat assembleRelease testDebugUnitTest --no-daemon
# Signed APK → app/build/outputs/apk/release/app-release.apk
```

**Signing Credential Precedence:**
1. Env vars: `COCONUT_KEYSTORE_PATH`, `COCONUT_KEYSTORE_PASSWORD`, `COCONUT_KEY_ALIAS`, `COCONUT_KEY_PASSWORD`
2. Gradle properties / git-ignored `local.properties`
3. Default keystore path: `~/.coconut/keystore/coconut-release.jks`

> **OneDrive Stability:** `gradle.properties` sets `kotlin.incremental=false` and `kotlin.compiler.execution.strategy=in-process` to prevent `.tab` / `kapt3` cache corruption under OneDrive sync. Always run **one** Gradle command at a time.

### Passive Sync Server
```powershell
cd server
.\.venv\Scripts\python.exe run.py --host 127.0.0.6 --port 10000
.\.venv\Scripts\pytest.exe tests/test_sync.py -q
```

### Verified Test Matrix (`v2.6.0` — 35 Android + 3 Server)

| Test Suite | Count | Coverage |
| :--- | :---: | :--- |
| `DatabaseMigrationTest` | 2 | `MIGRATION_6_7` data preservation + SQLite backup integrity check |
| `DnsPacketParserTest` | 3 | DNS query building, multi-subdomain parsing, truncation guards |
| `DnsScheduleTest` | 2 | Window boundary checks & next-alarm epoch calculation |
| `DnsUpstreamResolverTest` | 3 | Multi-DNS block-wins / DoH / upstream error handling |
| `SafeSearchAndScheduleTest` | 7 | Google/YouTube/Bing/DDG/Brave VIPs, live VIP refresh, 12H formatting, Focus→Night zero loophole, YT Shorts URL regex, permanent `11:00 PM – 6:00 AM` constants |
| `LemonPolicyCoordinatorTest` | 3 | Effective DNS desired & mandatory lock evaluation |
| `NotificationAndRecoveryTest` | 3 | VPN revoke/recover notification logic |
| `QuarantineTest` | 8 | Quarantine timer & lock invariants |
| `AppLockTest` | 2 | App lock state transitions |
| `AppLoadingStateTest` | 2 | Installed-app loading state machine |
| `server/tests/test_sync.py` | 3 | Idempotency, LWW merge, tombstone delete-wins |

---

## 8. Security & Privacy Model

- **Zero Telemetry / Zero Analytics:** Zero Firebase, Crashlytics, ad SDKs, or external logging.
- **Zero DNS Query History on Disk:** DNS packets are parsed and answered transiently in volatile RAM and discarded immediately.
- **Strict On-Device Accessibility Scope:** `SnapAccessibilityService` inspects package transitions for snapped apps and only reads view IDs / URL bars inside `com.google.android.youtube` and explicitly listed browsers when Shorts blocking is active—never passwords, messages, or non-browser screens. Zero data ever leaves the phone.
- **Tailnet-Only Sync:** Sync traffic crosses WireGuard-encrypted Tailscale HTTPS (`:8442`); the backend binds strictly to loopback (`127.0.0.6:10000`).
- **Clean Uninstall:** No device-owner lockouts or hidden persistence—disable Accessibility/VPN in Android Settings anytime.

---

## 9. Troubleshooting & Android Constraints

| Issue | Fix |
| :--- | :--- |
| **Samsung One UI: *"App was denied access"*** on Accessibility | Trigger the popup once → **Settings → Apps → Lemon → ⋮ → Allow restricted settings** → re-open **Settings → Accessibility → Installed apps → Lemon** → **On**. |
| **YT Shorts blocker not reacting after upgrading to `v2.6.0`** | Toggle **Settings → Accessibility → Installed apps → Lemon** **Off → On** once so One UI reloads `canRetrieveWindowContent="true"`. |
| **SafeSearch seems bypassed in Chrome** | Disable Chrome **Settings → Privacy and security → Use secure DNS** and set Android **Private DNS** to **Off** so DNS routes through Lemon's local TUN. |
| **Tailscale toggle doesn't switch in background** | Open the **Tailscale** app once after install/reboot and set Tailscale battery usage to **Unrestricted**. |
| **Why do Tailscale and Lemon pause each other?** | Android OS allows only **1 active `VpnService`** per user profile. Use Lemon's built-in **Tailscale VPN** toggle or **`Sync & off`** one-tap flow (see [§2.8](#28-tailscale-vpn-control--one-tap-sync-restore)). |
| **New toggle (`block_youtube_shorts`) not persisting to MongoDB yet** | Restart the elevated `Basket Suite Launch` task/process on PC once so the live FastAPI server reloads `sync_service.py`. |

---

<div align="center">
  <sub>Part of the <b>Basket / Fruits</b> ecosystem • Sister app to <b>Cherry</b> • Built with Kotlin, Jetpack Compose, FastAPI & MongoDB</sub>
</div>
