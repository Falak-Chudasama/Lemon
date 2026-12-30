<div align="center">
  <img src="../client/public/lemon-icon.svg" alt="Lemon Icon" width="84" height="100" />

  # Lemon — Android Client (`v2.5.1`)

  **Android-first self-control & parallel local DNS firewall with Tailscale MongoDB sync.**

  *Sister app to **Cherry** in the **Basket / Fruits** ecosystem. Built with Kotlin, Jetpack Compose, Room v9, `AccessibilityService`, and a DNS-only loopback `VpnService`.*

  <br />

  [![Platform](https://img.shields.io/badge/Platform-Android%2010%2B%20(API%2029--35)-3DDC84?style=flat-square&logo=android)](https://developer.android.com)
  [![Version](https://img.shields.io/badge/Version-2.5.1%20(vc9)-FACC15?style=flat-square)](#)
  [![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org/)
  [![Room](https://img.shields.io/badge/Storage-Room%20(SQLite%20v9)-FFA000?style=flat-square)](https://developer.android.com/training/data-storage/room)
  [![Sync](https://img.shields.io/badge/Sync-Tailscale%20%2B%20MongoDB-47A248?style=flat-square)](../README.md)
</div>

---

## Key Capabilities

- **Snap (Apps & Sites):** Zero-latency foreground app interception (`SnapAccessibilityService`) with reinstall recovery, protected system-package checks, two-step biometric + `SNAP` confirmation, DNS-only site blocking/allowlisting, 30-day delayed unblock/allow queue, real `128×128` app icons, and cached site favicons (`SiteIconCache`).
- **Virtualized High-Speed UI:** `LazyColumn` `itemsIndexed` with stable keys for installed apps and sites, lock-free `LruCache` icon loaders, isolated 1 Hz countdown composables, and `All | Snapped` selector (turns **red** on `Snapped`).
- **Parallel Multi-DNS Engine:** `CoconutVpnService` routes **only** `10.255.0.2` / `fd00::2` (UDP + TCP DNS). Fans queries out across all enabled matching servers (`ALWAYS`, `FREE_TIME`, `FOCUS_NIGHT`) with **block-wins consensus** and custom IP/DoT/DoH auto-detection.
- **Mandatory 12H Night Lock:** Always enforced during its editable **12H** window (`11:00 PM – 6:00 AM` default, no toggle switch). Priority order (`QUARANTINE → NIGHT → FOCUS → FREE_TIME`) prevents any loophole when Focus expires inside Night Lock.
- **Live-Verified SafeSearch & YouTube Restricted:** Forces official IPv4 VIPs for Google (`216.239.38.120`), YouTube (`216.239.38.120`), Bing (`150.171.27.16`), DuckDuckGo (`20.207.72.188`), and Brave Search (`15.197.160.66`), suppresses `AAAA`/`HTTPS` records with `NODATA`, refreshes live VIPs on physical network changes, and checks Night Lock directly on the packet hot-path.
- **HaGeZi Blocklists (Any Network):** TIF Mini, NSFW, and Multi PRO Mini update over Wi-Fi or mobile data with streaming `useLines` parsing and atomic swaps.
- **Tailscale MongoDB Sync:** Outbox queue (`SyncManager`, `SyncClient`, `SyncWorker`) pushes local mutations and pulls snapshots from `https://leopard.tail067772.ts.net:8442` whenever Tailscale connects. Separate redundant `Backup` button removed—`Sync` handles both queued ops and initial seed automatically.
- **Cherry-Parity Lock Screen:** Exact `MainActivity` biometric state machine (`BIOMETRIC_STRONG → BIOMETRIC_WEAK`, 5-attempt / 5-minute cooldown, PIN fallback on permanent lockout, always-accessible `Tap to unlock` pill with tinted `fingerprint.svg`).

---

## Design System

Matches **Cherry**'s layout, spacing, shadows, and responsive ergonomics with `Azeret Mono` replacing `Newsreader`:

- **Fonts:** `Host Grotesk` (UI/body/labels/buttons) + `Azeret Mono` (wordmark, page titles, lock screen, domains/endpoints, `tnum` counters).
- **Palette:** Light `#FFFFFF` / `#FACC15` / `#FFF2B2` lock • Dark `#121211` / `#1C1C1A` / `#FBDB7B` / `#32322F` lock.
- **Icons:** Pure vector `ic_lemon_mark.xml` and `ic_launcher_foreground.xml` (scaled `0.649` from `Lemon.svg` to match Cherry's `0.610`), plus custom-tinted `ic_fingerprint.xml`.

---

## Build, Install & Test

Requires **JDK 17** and **Android SDK Platform 35** (`minSdk = 29`, `compileSdk = 35`, `targetSdk = 35`).

```powershell
# Signed release APK + full unit tests (run one Gradle command at a time on OneDrive)
.\gradlew.bat assembleRelease testDebugUnitTest --no-daemon

# Output: app/build/outputs/apk/release/app-release.apk
```

Release signing resolves from env vars (`COCONUT_KEYSTORE_PATH`, `COCONUT_KEYSTORE_PASSWORD`, `COCONUT_KEY_ALIAS`, `COCONUT_KEY_PASSWORD`), git-ignored `local.properties`, or `~/.coconut/keystore/coconut-release.jks`.

> **Build stability:** `gradle.properties` sets `kotlin.incremental=false` and `kotlin.compiler.execution.strategy=in-process` to prevent OneDrive incremental-cache lock corruption. Always run a single Gradle invocation at a time.

> **Samsung One UI Accessibility tip:** On *"App was denied access"*, open **Settings → Apps → Lemon → ⋮ → Allow restricted settings**, then enable **Settings → Accessibility → Installed apps → Lemon**.

---

## Current Verification (`v2.5.1`)

- **33/33** Android unit tests passing across 10 suites (`DatabaseMigrationTest`, `DnsPacketParserTest`, `DnsScheduleTest`, `DnsUpstreamResolverTest`, `SafeSearchAndScheduleTest`, `LemonPolicyCoordinatorTest`, `NotificationAndRecoveryTest`, `QuarantineTest`, `AppLockTest`, `AppLoadingStateTest`).
- Signed release passes `minifyReleaseWithR8` (with hardened `kotlinx.serialization` / WorkManager rules) and `lintVitalRelease`.
- See the root [README.md](../README.md) for the passive Tailscale MongoDB sync server overview.
