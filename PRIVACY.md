# Privacy Policy — BackupKeys

**Last updated:** December 2026

BackupKeys is designed to be completely private and offline.

- **No data collection:** BackupKeys does not collect, store, share, or sell any personal data, analytics, telemetry, crash logs, or identifiers.
- **No internet access:** The app does not declare the `INTERNET` permission and cannot send data off your device.
- **No AccessibilityService:** BackupKeys does not read screen content, keystrokes, notifications, or messages.
- **Local settings only:** All preferences are stored locally on your device using Android `SharedPreferences`.

## Permissions Used
- `VIBRATE` — Optional haptic feedback tick on gestures.
- `SYSTEM_ALERT_WINDOW` — Draws the optional Assistive Ball, Edge Swipe Strips, and Glassy Popup.
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` — Keeps user-enabled overlays running reliably.
- `POST_NOTIFICATIONS` — Displays the quiet ongoing overlay status notification with a Stop button.
- `RECEIVE_BOOT_COMPLETED` — Restores overlays after reboot *only if* you enable **Start on boot**.
- Optional Device Admin (`<force-lock />` only) — Used solely to lock the screen when you trigger a Lock action.

## Contact
For questions or issues, please open an issue at https://github.com/kushalmu/BackupKeys/issues.
