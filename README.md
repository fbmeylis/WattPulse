# WattPulse — Dynamic Material You Charging Speed Widget

A lightweight Android app and home screen widget focused **exclusively on phone charging speed** (`W`, `mA`, `V`, session peak `W`, **Wireless Qi vs Cable**, and **live Time-to-Full ETA**) with native Android 12–15 **Material You dynamic wallpaper theming**, a **Circular `1×1` Speedometer Dial**, a custom **10-Bar Live Charging Status Notification**, and a one-tap **Extreme Charging** button.

## Download APK (Direct Install)

Tap below on your Android phone to download the ready-to-install `.apk` directly from GitHub Releases (no zip extraction needed):

- **[Download WattPulse.apk (Latest Release `v1.3.0`)](https://github.com/fbmeylis/WattPulse/releases/latest/download/WattPulse.apk)**
- [View All Releases (`v1.3.0`)](https://github.com/fbmeylis/WattPulse/releases/latest)

## Highlights

- **Wireless Qi vs Cable Detection & Speed**:
  - Measures live charging wattage (`W`), current (`mA`), and voltage (`V`) on both **Wireless Qi / Qi2 pads** and **Wired USB-C / AC cables** (with coil-ripple current averaging fallback for wireless chargers).
  - Clearly distinguishes **Wireless** (induction wave bolt icon `((⚡))` + `Wireless` / `Qi` badge) vs **Cable** (plug bolt icon + `Cable` badge) across every widget, the app, the status bar icon, and the Live Charging Status notification.
- **Live Speed-Based Time-to-Full (`ETA`) Everywhere**:
  - Calculates real-time remaining minutes until `100%` (`Full in 24m` / `1h 12m` / `Charged · 100%`) at your current charging speed (incorporating coulomb counter capacity and CV-phase taper modeling), updating live on **all 4 widgets (`1×1` Circle, `2×1`, `3×1`, `2×2`)**, the **Live Status Notification**, and the **Companion App**.
- **Circular `1×1` Speedometer Dial + 4 Responsive Sizes**:
  - **1×1 Circle Dial (`1×1`)**: Floating `1:1` round Material You chronograph dial with a 12-segment `270°` radial speedometer arc, Wireless/Cable crest, center `W` readout, live `Qi 38m` / `⚡ 24m` ETA sub-line, and a 6-o'clock `⚡ W` / `MAX W` Extreme Charging toggle pill. **Tapping the `1×1` circle opens the WattPulse app directly**, while its bottom button toggles Extreme Charging.
  - **Compact Pill (`2×1`)**: Wireless/Cable badge + tabular `W` readout + `Wireless · 38m` / `Cable · 24m` line + `⚡` / `MAX` toggle.
  - **Wide Bar (`3×1` / `4×1`)**: Hero `W` readout + `⚡ Boost` / `⚡ Extreme` button + `Wireless · Fast` / `Cable · Super Fast` pill + 10-segment Material You power gauge + `Full in 24m` ETA pill.
  - **Bento Card (`2×2` / `3×2`)**: Large editorial `40sp` `W` readout + battery `%` & `Peak W` + 10-segment power gauge + highlighted `Full in 24m` pill.
- **Live Charging Status & Custom Material You Notification (1-Tap Enable / Disable)**:
  - Dedicated animated **Live Status & Notification Studio Card** in the app with a pulsing status beacon, live shade preview, **`10-Bar Gauge` vs `Minimal Bar`** style switcher, **`Preview`** test button, and a prominent **Enable / Disable Live Status & Notification** button.

## Build From Source (Android Studio)

1. Open this repository in **Android Studio Ladybug (or newer)**.
2. Let Gradle sync automatically (uses Gradle `8.10.2` and JDK `17`).
3. Connect your Android phone with USB Debugging enabled and click **Run (`▶`)**.
