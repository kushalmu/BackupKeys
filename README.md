# BackupKeys

Ultra-lightweight, zero-bloat Android substitute for physical **Volume Up / Down** and **Lock Screen** buttons — built **without `AccessibilityService`**.

- **Pure Kotlin + native Android Views** (zero third-party runtime dependencies)
- **No `AccessibilityService` · No `INTERNET` permission**
- **Minimum Android:** Android 9 (API 28)
- **Minimal permissions:** `VIBRATE`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE` (`specialUse`), `POST_NOTIFICATIONS`, optional `RECEIVE_BOOT_COMPLETED`, and an optional minimal Device Admin (`<force-lock />` only) for screen locking

## What's New in v6 — Immersive UI

- **Elastic Edge Pull Arc → Vertical Volume Pill** (`EdgeFeedbackOverlay.kt`) — pure hardware-accelerated `Canvas` Bezier curve bends out from your edge as you pull inward, then smoothly morphs into a vertical glass volume capsule with live fill and `%` readout (no duplicate system volume bar; subtle micro-haptics on each step; 0% idle cost).
- **Assistive Ball Morph + Interactive Drag-Scrub Volume Popup** — popup springs out from the ball's exact edge/height position and retracts back on dismiss. Drag horizontally across the volume bar to scrub volume smoothly from 0% to 100%.
- **Interactive Home Phone Preview** — drag the **Ball** (snaps left/right & vertically) and **Edge Strips** directly inside the Home phone frame to reposition them live.
- **Smooth Transitions + Subtle Glass Shimmer** — event-driven fade/slide tab & editor transitions, plus a single subtle diagonal specular shimmer sweep on **Glossy Dreamy** surfaces (0% idle loop, automatically skipped in Lite mode). **Quiet Luxury** remains the clean OLED default.

## What's New in v5 — UI updates

- **Two Curated Themes** (switch live in **Settings → Appearance → Theme**):
  - **Quiet Luxury** — CRED × Apple Settings inspired pure `#000000` OLED canvas, borderless `#111113` grouped sheets, inset hairlines, monochrome white active states.
  - **Glossy Dreamy** — deep twilight aurora backdrop (zero-cost static radial gradient), frosted translucent sheets with crisp specular rims, pearl-lilac gradients.
- **Calm 3-Tab Shell + Drill-Down Editors** — replaced the single long scroll wall with **Home**, **Gestures**, and **Settings**, plus focused per-gesture editors (`← Back`).
- **Live Phone-Outline Preview** — Home renders your actual enabled **Ball** and **Edge Strips** live inside a minimal monochrome phone frame.
- **Custom Minimalist Controls (zero dependencies)** — custom slim pill `ToggleSwitchView`, `HairlineSliderView` (commit-on-release for zero overlay thrash), `BottomSheetPicker` (replacing stock `AlertDialog` boxes), and uniform 1.75dp stroke vector icons.
- **Cleaner Glassy Popup & Dialogs** — automatically restyle for Quiet Luxury and Glossy Dreamy.

## What's New in v2.4.0

- **Interactive Gesture Practice Tour** — 4-step OLED try-it walkthrough (`GestureTourDialog.kt`) covering **Assistive Ball** (Tap / Double-tap / Hold), **Edge Swipe Strip** (Swipe inward / Slide volume), **Proximity Wave** (live distance & earpiece finder), and **Flip Face-Down** (live Z-axis orientation).
- **Direct Card Launchers** — open any step directly from the Assistive Ball, Edge Strips, Proximity, Flip, or the quick **Gesture Tour** button.
- **Haptic Feedback moved cleanly** into the Reliability card alongside Start on Boot & Lite mode.

## What's New in v2.4

- **Precision Back-Tap Engine (`BackTapDetector`)** — 50 Hz `SENSOR_DELAY_GAME` (only while Back Tap is ON & screen is ON; 0% when locked/off), **optional Gyroscope veto** (auto-used when hardware present), high-pass baseline, Z-axis dominance, quiet-before gate, peak-and-settle hysteresis, same-polarity rebound rejection, drop ceiling, and tap-amplitude similarity matching.
- **Double-Tap & Triple-Tap + Strictness** — choose **Double-tap** or **Triple-tap** (virtually zero false triggers) and **Relaxed / Balanced / Strict**.
- **Interactive OLED Calibration & Verify Sheet** — tap the back 3 times (or shake once) to auto-tune the exact threshold for your phone & case, then immediately verify with live accept/reject diagnostics (`Quiet`, `XY bump`, `Rotation veto`, `Rebound`, `Tap ✓`, `DETECTED ✓`).
- **Expanded Unit Tests** — 20 pure-JVM unit tests (11 Shake + 9 Back-Tap waveform tests).

## What's New in v2.3

- **Built for Low-End & Lag-Free Use**
  - **Zero-layout live meters** — both the Glassy Popup volume bar and the Settings Shake meter now animate with GPU `scaleX` / `translationX` instead of triggering `requestLayout()` every frame.
  - **Zero WindowManager thrash** — sliders commit preferences on release (updating the preview live at 60 fps while dragging instead of destroying & re-adding overlays 40×/sec).
  - **Zero-allocation sensor hot path** — `SensorGestureController` caches active settings in plain primitives so `onSensorChanged` performs zero `SharedPreferences` lookups or enum allocations.
  - **Scroll-preserving renders** — removed heavy `LayoutTransition` bulk teardowns and preserved `scrollY` across toggles.
  - **Lite / Low-end mode** — auto-detects `ActivityManager.isLowRamDevice` and disabled system animators (plus a manual toggle) to disable live blur and UI animations.
  - **Cached screen bounds** during Assistive Ball dragging.
- **Modular `UiTheme.kt`** — shared OLED tokens and lightweight view helpers.
- **CI/CD & Release Signing** — added GitHub Actions workflows ([`ci.yml`](.github/workflows/ci.yml) & [`release.yml`](.github/workflows/release.yml)) with `SHA256SUMS.txt` generation and optional release keystore signing via GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) or local `keystore.properties` (gitignored).
- **Expanded Tests** — 11 pure-JVM unit tests in `ShakeDetectorTest`.

## What's New in v2.2

- **First-Run Setup & Presets** — Minimal 2-step OLED setup flow (`Display over other apps` → pick a starter preset: **Minimal**, **One-Handed**, or **Broken Buttons**). Replayable anytime from the footer.
- **Multi-Stream Glassy Popup** — Tap the `Media ▾` pill inside the popup to switch live volume control between **Media**, **Ring**, **Alarm**, and **Call**.
- **Accent Theme Swatches** — Keep CRED monochrome white as default, or pick **Ice**, **Mint**, or **Coral** across the UI, Assistive Ball, and Glassy Popup.
- **JSON Export / Import** — Back up and restore all settings via Android's built-in file picker (SAF) — zero storage permissions required.

## What's New in v2.1

- **Reliability & Android Polish** — Optional **Start on boot** receiver, **Battery Optimization check** with one-tap App Info link, **System Gesture Exclusion** on edge strips (so edge swipes don't fight the Back gesture), and a **Pause/Resume Quick Settings Tile**.
- **Live Visual Previews** — Miniature **Assistive Ball live preview** (toggle Active / Idle right in Settings) and **Edge Strip highlight pulse** when dragging placement sliders.
- **Live Volume Sync in Glassy Popup** — Syncs the volume bar immediately even when volume changes via Bluetooth or hardware buttons (only listens while popup is open).
- **Testable Shake Engine** — Pure-Kotlin `ShakeDetector` with JUnit unit tests covering back-and-forth shakes, same-direction bumps, cooldowns, quick flicks, walking noise, and peak expiry.
- **Open-Source Readiness** — Added MIT [`LICENSE`](LICENSE), [`PRIVACY.md`](PRIVACY.md), and a GitHub bug report template.

## What's New in v2.0

- **Rebuilt Shake Engine** — `SENSOR_DELAY_UI` (~16 Hz, screen-on only), 3D low-pass gravity filter, Schmitt-trigger hysteresis (fixes v1's peak-reset bug), axis-reversal check, monotonic timestamps, and **Strict** (back-and-forth) vs **Quick** (single flick) modes.
- **Live Shake Calibration Meter** — Real-time G-force bar & gold threshold marker inside Sensor Gestures (runs only while Settings is open and expanded).
- **True OLED Black UI** — Pure `#000000` background, sculpted matte obsidian cards, monochrome high-contrast CTAs, crisp tabular readouts, and tactile press feedback with zero continuous GPU animation loops.
- **Upgraded Glassy Popup** — Live media volume bar & percentage readout, smooth enter/exit transitions, and OLED-black frosted aesthetic.

## Features

- **Assistive Ball** — Draggable floating button with Dot / Pill / Ring / Icon styles, Small / Medium / Large sizes, separate Active & Idle opacity (down to `0%`), idle timeout, auto-tuck into edge (Stay visible / Peek / Full), lock position mode, auto-hide in landscape, and customizable actions for Tap, Double-tap, Long-press, Swipe Inward, Swipe Up, and Swipe Down.
- **Edge Swipe Strips** — Left / Right / Both configurable strips with adjustable vertical position, height, width, and tint. Supports continuous vertical slide volume plus customizable Swipe Inward, Double-tap, and Long-press actions.
- **Glassy Popup Panel** — Opens Android's built-in volume bar, `Vol −`, `Mute / Unmute`, `Vol +`, and `Lock Screen`. Uses live cross-window blur on Android 12+ with a frosted translucent fallback on Android 9–11.
- **Sensor Gestures** *(all OFF by default, auto-paused when the screen turns off)* — Shake, Proximity Wave (ignored during phone calls), Flip Face-Down, and experimental Back Double-Tap.
- **0% Overhead Extras** — 3 Quick Settings Tiles (`BackupKeys` Pause/Resume, `Volume Bar`, `Lock Screen`), 3 launcher app shortcuts (`Volume`, `Popup`, `Lock`), and 2 pinnable 1×1 home screen widgets.

## License & Privacy

Licensed under the [MIT License](LICENSE). See [PRIVACY.md](PRIVACY.md) for the offline/zero-data commitment.

## Build

```bash
./gradlew assembleRelease
```

The minified release APK is written to `app/build/outputs/apk/release/app-release.apk`.

## Setup on Device

1. Install `BackupKeys-v1.0.apk` on your Android 9+ device.
2. Open **BackupKeys** and tap **Grant** to allow **Display over other apps**.
3. *(Optional)* Tap **Enable** next to **Screen Lock Permission** to allow locking the screen (requests only the single `<force-lock />` Device Admin policy; tap **Disable** there before uninstalling).

> **Notes:**
> - Using `DevicePolicyManager.lockNow()` may require your PIN/pattern instead of fingerprint unlock on some Android versions.
> - Android does not allow normal software apps to wake the screen from deep sleep — pair BackupKeys with your phone's built-in **Double-tap to wake**, **Lift to wake**, or **Fingerprint sensor**.
