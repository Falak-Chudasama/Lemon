<div align="center">

  <img src="client/public/lemon-icon.svg" alt="Lemon Logo" width="88" height="104" />

  # Lemon

  **Sovereign, Android-first self-control & parallel local DNS firewall with Tailscale MongoDB sync.**

  Sister app to **Cherry** in the **Basket / Fruits** suite.  
  Enforces zero-latency app & site snapping, parallel multi-DNS filtering, mandatory 12-hour Night Lock, and live-verified SafeSearch on Android—while a **passive sync-only server** backs up your state to MongoDB over Tailscale.  
  Zero cloud accounts. Zero telemetry. Zero desktop enforcement.

  <p align="center">
    <img src="https://img.shields.io/badge/Client-Android%2010%2B%20(API%2029--35)-3DDC84?style=for-the-badge&logo=android" alt="Android 10+" />
    <img src="https://img.shields.io/badge/Version-2.5.1%20(vc9)-FACC15?style=for-the-badge" alt="Version 2.5.1" />
    <img src="https://img.shields.io/badge/Sync-Tailscale%20%2B%20MongoDB-47A248?style=for-the-badge&logo=mongodb" alt="Tailscale MongoDB Sync" />
    <img src="https://img.shields.io/badge/DNS-Multi--Upstream%20Parallel-2563EB?style=for-the-badge" alt="Parallel Multi-DNS" />
    <img src="https://img.shields.io/badge/Server-Passive%20Sync--Only-6B7280?style=for-the-badge&logo=fastapi" alt="Passive Sync-Only" />
  </p>

  <p align="center">
    <a href="#why-lemon">Why Lemon</a> •
    <a href="#architecture">Architecture</a> •
    <a href="#features-v251">Features</a> •
    <a href="#design-system-cherry-parity">Design System</a> •
    <a href="#project-structure">Project Structure</a> •
    <a href="#getting-started">Getting Started</a> •
    <a href="#verification">Verification</a>
  </p>

</div>

---

## Why Lemon?

Lemon solves the biggest gap in standalone Android blockers: **if you reinstall the app, you lose every snapped app, blocked site, custom DNS server, and schedule.**

- **Android enforces everything; desktop enforces nothing:** The FastAPI backend (`server/`) runs strictly in **passive sync-only mode** (`SYNC_ONLY_MODE=True`, `ENABLE_DESKTOP_ENFORCEMENT=False`). It never binds port 53, never touches Windows DNS adapters, and never runs activity collectors.
- **Instant Tailscale-only backup & restore:** When you toggle Tailscale on, Lemon pushes queued local outbox operations and pulls the authoritative MongoDB snapshot over `https://leopard.tail067772.ts.net:8442` (tailnet-only via Nginx `127.0.0.1:9002` → `127.0.0.6:10000`).
- **Multiple DNS servers running together:** Instead of Android's single Private DNS slot, Lemon fans queries out in parallel across **all enabled DNS servers** (DoH, DoT, or plain IP/UDP) using **block-wins consensus**.
- **Retired webapp kept accessible:** `client/` remains reachable as a read-only status page explaining that enforcement lives exclusively on Android.

---

## Architecture

```text
┌──────────────────────────────────────────────────────────┐
│                 Android Client (v2.5.1)                  │
│   SnapScreen   │    DnsScreen    │   SettingsScreen      │
│   Host Grotesk + Azeret Mono  •  Vector Lemon.svg        │
│   Cherry-parity Lock Screen (Biometric + 5m Cooldown)    │
└───────────┬──────────────────────────┬───────────────────┘
            │ Room v9 (SQLite)         │ Outbox Sync (HTTPS)
            ▼                          ▼ (Tailnet only)
┌────────────────────────┐   ┌─────────────────────────────┐
│  On-Device Enforcers   │   │    Nginx (:9002)            │
│ • SnapAccessibilitySvc │   │    tailscale serve :8442    │
│ • CoconutVpnService    │   └──────────────┬──────────────┘
│   - Local DNS-only TUN │                  ▼
│   - Multi-DNS Fan-Out  │   ┌─────────────────────────────┐
│   - SafeSearch VIPs    │   │ FastAPI Sync Server         │
│   - HaGeZi Feeds       │   │ 127.0.0.6:10000             │
└────────────────────────┘   │ SYNC_ONLY_MODE = True       │
                             │ MongoDB: Basket Suite/lemon │
                             └─────────────────────────────┘
```

> **Android 1-VPN note:** Android permits one active `VpnService` at a time. When you switch on Tailscale to sync, Lemon cleanly yields the slot without spamming notifications and shows a one-tap **Resume** banner on the DNS screen afterward.

---

## Features (`v2.5.1`)

### 1. Snap — Apps & Sites
- **Zero-latency app interception** via `SnapAccessibilityService` (`GLOBAL_ACTION_HOME` + `BlockedAppActivity`), with package reinstall reconciliation and protected system-app safeguards.
- **Two-step confirmation** (biometric + typing `SNAP`) to prevent accidental blocks.
- **DNS-only site snapping** with single or bulk entry, Allow/Block tabs, and **30-day delayed removal** for unblock/allow changes.
- **Real icons:** crisp `128×128` app icons (`AppIconCache`) and live site favicons (`SiteIconCache` with memory + disk cache via Google S2 → DuckDuckGo → `/favicon.ico`) that load **even when the target domain is DNS-blocked**.
- **Clean UX:** 2-cell telemetry bar (`Apps` | `Sites`), virtualized `LazyColumn` rows (`itemsIndexed` with stable keys) for 150–300+ installed apps, and an `All | Snapped` selector that turns **red** on `Snapped`.

### 2. Multi-DNS, Focus Mode & Mandatory 12H Night Lock
- **Parallel multi-DNS engine** supporting custom **IP/UDP**, **DoT**, and **DoH** servers with auto-protocol detection and quick presets (AdGuard, AdGuard Family, CleanBrowsing Family, Cloudflare, Cloudflare Security, Quad9, Control D, Google).
- **Schedule-aware DNS routing:** run certain DNS servers during `Free time`, stricter servers during `Focus / Night`, or `Always` — all enabled matching servers run together with **block-wins consensus**.
- **Mandatory Night Lock (no toggle):** always enforced during its configurable **12H** window (`11:00 PM – 6:00 AM` default, `TimePickerDialog` in 12H mode). Persisted as `enabled = true` across migrations, sync snapshots, and runtime policy.
- **Zero Focus/Night loophole:** strict priority order (`QUARANTINE → NIGHT → FOCUS → FREE_TIME`) guarantees that Focus Mode expiring inside `11:00 PM – 6:00 AM` (e.g., started at `10:30 PM` for `60m`) transitions seamlessly into Night Lock with zero gap.
- **Live-verified SafeSearch & YouTube Restricted:**
  - Enforces official IPv4 VIPs for **Google** (including regional & `m.google.*`), **YouTube** (`restrict.youtube.com`), **Bing** (`strict.bing.com`), **DuckDuckGo** (`safe.duckduckgo.com`), and **Brave Search** (`safesearch.brave.com`).
  - Suppresses `AAAA` (28) and `HTTPS`/`SVCB` (65) records with `NODATA` on both UDP and TCP paths.
  - Dynamically refreshes live VIPs over the physical network on connectivity changes so CDN IP rotations don't break enforcement.
  - Forced **ON** (`Locked` pill) during Night Lock, Focus Mode, and Quarantine — directly checked on the VPN packet hot-path even if OS alarms are delayed. *(Turn off Chrome "Use secure DNS" / Android Private DNS so browsers use Lemon's local DNS.)*
- **HaGeZi Blocklists (no Wi-Fi gate):** TIF Mini (malware/phishing), NSFW (adult), and Multi PRO Mini (ads/trackers) update over **Wi-Fi or mobile data** with streaming `useLines` parsing and atomic file replacement.

### 3. Cherry-Parity Security & Lock Screen
- Biometric lock flow copied directly from **Cherry** (`MainActivity.kt` + `LemonLockScreen`): `BIOMETRIC_STRONG → BIOMETRIC_WEAK`, `onResume`/`onWindowFocusChanged` retry, `onStop` relock, **5-attempt / 5-minute cooldown**, and device PIN fallback on permanent lockout.
- Always displays a tappable **Tap to unlock** pill (using custom-tinted `fingerprint.svg`) when not locked out so Samsung One UI transient `ERROR_CANCELED` states can never trap the user.
- Strict Mode settings anti-tamper guard with PBKDF2-HMAC-SHA256 (`100,000` iterations).

### 4. Performance Optimizations
- Virtualized `LazyColumn` rows with stable keys and zero-frame cached icon lookups (`LruCache`, lock-free).
- Countdown timers isolated to leaf composables (`FocusCountdownSubtitle`, quarantine banner) to eliminate 1 Hz full-app recomposition.
- Throttled DNS telemetry emissions (`500 ms`), 8-thread DNS executor, `beyondViewportPageCount = 0`, and Cherry's VPN-transition sync guard with 15 s resume cooldown.

---

## Design System (Cherry Parity)

Lemon mirrors **Cherry's** exact responsive layout grammar, replacing Cherry's serif (`Newsreader`) with **`Azeret Mono`** for a sharper networking identity:

| Aspect | Specification |
| :--- | :--- |
| **Typography** | `Host Grotesk` for all UI/body/labels/buttons; `Azeret Mono` for wordmark (`16.sp`), page titles (`24.sp`), lock screen (`30.sp`), domains/endpoints, and `tnum` counters |
| **Palette** | Light: `#FFFFFF` canvas, `#FACC15` accent, `#FFF2B2` lock canvas • Dark: `#121211` canvas, `#1C1C1A` cards, `#FBDB7B` accent, `#32322F` lock canvas |
| **Icons** | Pure vector `Lemon.svg` (`ic_lemon_mark.xml` + `ic_launcher_foreground.xml` scaled `0.649` to optically match Cherry's `0.610`) and custom-tinted `fingerprint.svg` |
| **Controls** | Spring-draggable `LemonParitySegmentedPills` (red active pill on `Snapped` / `Blocked`), compact `44×26dp` `LemonToggle`, unified `LemonTelemetryBar`, single-level `20.dp` cards |
| **Time Format** | **12-hour (`12H`)** system everywhere |

---

## Project Structure

```text
lemon/
├── android-client/          # Active Android client (Kotlin, Compose, Room v9, VpnService)
│   ├── app/src/main/java/com/coconut/
│   │   ├── data/            # Room entities, DAOs, migrations (v1→v9), repository
│   │   ├── dns/             # Local DNS TUN, packet parser, multi-DNS fan-out, SafeSearch, HaGeZi
│   │   ├── policy/          # Policy coordinator, Focus Mode, Quarantine, Strict Mode, notifications
│   │   ├── security/        # App lock & biometric helpers
│   │   ├── service/         # SnapAccessibilityService
│   │   ├── sync/            # Tailscale outbox SyncClient, SyncManager, SyncWorker, SyncPreferences
│   │   └── ui/              # Cherry-parity theme, components, Snap/DNS/Settings screens, icon caches
│   └── README.md            # Android-specific build & architecture guide
├── server/                  # Passive FastAPI + Motor MongoDB sync-only backend (127.0.0.6:10000)
│   ├── app/services/sync_service.py
│   └── tests/test_sync.py
└── client/                  # Retired webapp kept accessible as a non-functional status page
```

---

## Getting Started

### Android Client (Build & Sign)
Requires **JDK 17** and **Android SDK Platform 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 29`).

```powershell
cd android-client
.\gradlew.bat assembleRelease testDebugUnitTest --no-daemon
```

Release signing resolves from environment variables (`COCONUT_KEYSTORE_PATH`, `COCONUT_KEYSTORE_PASSWORD`, `COCONUT_KEY_ALIAS`, `COCONUT_KEY_PASSWORD`), git-ignored `local.properties`, or `~/.coconut/keystore/coconut-release.jks`.

> **Samsung One UI sideload tip:** If Accessibility shows *"App was denied access"*, go to **Settings → Apps → Lemon → ⋮ → Allow restricted settings**, then enable **Settings → Accessibility → Installed apps → Lemon**.

### Passive Sync Server (MongoDB over Tailscale)
The server binds to `127.0.0.6:10000`, proxied through Nginx `127.0.0.1:9002` and served to your tailnet via `tailscale serve --https=8442`.

```powershell
cd server
.\.venv\Scripts\python.exe run.py --host 127.0.0.6 --port 10000
```

Health check: `http://127.0.0.1:9002/api/system/health` (`mode: "sync_only"`, `desktop_enforcement: false`).

---

## Verification

```powershell
# Android unit tests (33/33 passing across 10 suites)
cd android-client
.\gradlew.bat testDebugUnitTest --no-daemon

# Server sync tests (3/3 passing)
cd ..\server
.\.venv\Scripts\pytest.exe tests/test_sync.py -q
```

Key suites include `SafeSearchAndScheduleTest` (Google/YouTube/Bing/DDG/Brave VIPs, live refresh, 12H formatting, zero-loophole Focus→Night Lock handoff), `LemonPolicyCoordinatorTest`, `DnsUpstreamResolverTest`, `DnsPacketParserTest`, `DatabaseMigrationTest`, `QuarantineTest`, and `AppLockTest`.

---

<div align="center">
  <sub>Part of the <b>Basket / Fruits</b> ecosystem • Sister app to <b>Cherry</b></sub>
</div>
