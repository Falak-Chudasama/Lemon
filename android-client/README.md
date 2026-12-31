<div align="center">
  <img src="../client/public/lemon-icon.svg" alt="Lemon Icon" width="84" height="100" />

  # Lemon — Android Client (`v2.6.0`)

  **Android-first self-control, parallel multi-DNS firewall, permanent `11:00 PM – 6:00 AM` Night Lock & YouTube Shorts blocker.**

  *For the complete system architecture, Mermaid diagrams, Room v10 ER diagram, API spec, SafeSearch VIP table, and troubleshooting guide, see the root **[README.md](../README.md)**.*

  <br />

  [![Platform](https://img.shields.io/badge/Platform-Android%2010%2B%20(API%2029--35)-3DDC84?style=flat-square&logo=android)](https://developer.android.com)
  [![Version](https://img.shields.io/badge/Version-2.6.0%20(vc10)-FACC15?style=flat-square)](#)
  [![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org/)
  [![Room](https://img.shields.io/badge/Storage-Room%20(SQLite%20v10)-FFA000?style=flat-square)](https://developer.android.com/training/data-storage/room)
  [![Tests](https://img.shields.io/badge/Unit%20Tests-35%2F35%20Passing-16A34A?style=flat-square)](#verification)
</div>

---

## Quick Highlights (`v2.6.0`)

- **Snap (Apps & Sites):** Zero-latency `SnapAccessibilityService`, 2-step biometric + `SNAP` confirmation, DNS-only site blocking with 30-day unblock/allow queue, real `128×128` app icons + cached site favicons (work even while DNS-blocked), virtualized `LazyColumn` rows, and red **`Snapped`** filter pill.
- **Parallel Multi-DNS:** `CoconutVpnService` routes **only** `10.255.0.2` / `fd00::2` (UDP + TCP 53), fans out concurrently across all enabled servers (`FREE_TIME`, `FOCUS_NIGHT`, `ALWAYS`) with **block-wins consensus**, DoT physical-network bootstrap, and custom IP/DoT/DoH auto-detection.
- **Permanent `11:00 PM – 6:00 AM` Night Lock:** Non-editable, no toggle, enforced in `MIGRATION_9_10`, `DnsScheduleManager`, `SyncManager`, and directly on the VPN + Accessibility hot-paths. Strict priority (`QUARANTINE → NIGHT → FOCUS → FREE_TIME`) prevents any Focus→Night loophole.
- **SafeSearch & YouTube Restricted:** Live-verified VIPs for Google (`216.239.38.120`), YouTube (`216.239.38.120`), Bing (`150.171.27.16`), DuckDuckGo (`20.207.72.188`), and Brave (`15.197.160.66`), `AAAA`/`HTTPS` `NODATA` suppression, dynamic physical-network refresh, forced ON during Focus / Night Lock / Quarantine.
- **YouTube Shorts Blocker:** Toggleable in free time and forced ON during Focus / Night Lock / Quarantine. Covers native `com.google.android.youtube` (`reel_*` IDs + selected `Shorts` tab fallback) and 9 mobile browser families (O(1) URL bar inspection matching `youtube.com/shorts`).
- **Tailscale Control:** Direct `com.tailscale.ipn.CONNECT_VPN` / `DISCONNECT_VPN` toggle in DNS & Settings + one-tap **`Sync & off`** auto-restore flow.
- **HaGeZi Blocklists:** No Wi-Fi restriction — updates over Wi-Fi or mobile data with streaming `useLines` parsing and atomic swaps.
- **Cherry-Parity Lock Screen:** Exact `MainActivity` biometric state machine (`BIOMETRIC_STRONG → BIOMETRIC_WEAK`, 5 attempts / 5m cooldown, PIN fallback, always-visible `Tap to unlock` pill with tinted `fingerprint.svg`).

## Build & Test

```powershell
# Run one Gradle task at a time on OneDrive
.\gradlew.bat assembleRelease testDebugUnitTest --no-daemon
```

- Requires **JDK 17** and **Android SDK Platform 35** (`minSdk = 29`, `compileSdk = 35`, `targetSdk = 35`).
- `gradle.properties` sets `kotlin.incremental=false` and `kotlin.compiler.execution.strategy=in-process` for OneDrive safety.
- Release APK outputs to `app/build/outputs/apk/release/app-release.apk` (passes `minifyReleaseWithR8` + `lintVitalRelease`).

## Verification

**35/35** unit tests passing across 10 JUnit suites (`DatabaseMigrationTest`, `DnsPacketParserTest`, `DnsScheduleTest`, `DnsUpstreamResolverTest`, `SafeSearchAndScheduleTest`, `LemonPolicyCoordinatorTest`, `NotificationAndRecoveryTest`, `QuarantineTest`, `AppLockTest`, `AppLoadingStateTest`).

> See **[../README.md](../README.md)** for full architecture diagrams, packet pipelines, DB ER diagram, API contract, and troubleshooting tips.
