# BlockP & BlockerHero Accessibility Watchdog

An Android watchdog app that:
1. **Monitors BlockP (`com.blocking.sites`)** for dropped AccessibilityService binders (`MALFUNCTIONING`) and automatically toggles it off/on behind a 100% opaque touch-blocking overlay (30s hard failsafe).
2. **Dismisses Accessibility Alert Notifications** via `NotificationListenerService` while shielding the screen with the overlay.
3. **Real-Time Screen Keyword Guard (Blocklist & Whitelist)**: Scans all interactive windows (including split-screen and floating/PiP windows) in real time; if a blocked keyword is found without a whitelist match, it draws the opaque overlay, closes floating/split windows, and forces the Home screen.
4. **BlockerHero (`com.blockerhero`) 23h Auto-Reset Macro (Behind the Scenes)**:
   - Raises the 100% opaque overlay before launching BlockerHero and returns home before hiding it.
   - Schedules resets every **23 hours** (rolling times past 12:00 PM back to 12:00 AM of that day) and retries if the phone is locked.

## Building the APK
Push this repository to GitHub; the included `.github/workflows/build-apk.yml` workflow builds `app-debug.apk` automatically on every push 