# WattPulse — Dynamic Material You Charging Speed Widget

A lightweight Android app and home screen widget focused **exclusively on phone charging speed** (`W`, `mA`, `V`, and session peak `W`) with native Android 12–15 **Material You dynamic wallpaper theming**, a **Circular `1×1` Speedometer Dial**, a custom **10-Bar Live Charging Status Notification**, and a one-tap **Extreme Charging** button.

## Download APK (Direct Install)

Tap below on your Android phone to download the ready-to-install `.apk` directly from GitHub Releases (no zip extraction needed):

- **[Download WattPulse.apk (Latest Release `v1.2.0`)](https://github.com/fbmeylis/WattPulse/releases/latest/download/WattPulse.apk)**
- [View All Releases (`v1.2.0`)](https://github.com/fbmeylis/WattPulse/releases/latest)

## Highlights

- **Live Charging Status & Custom Material You Notification (1-Tap Enable / Disable)**:
  - Dedicated animated **Live Status & Notification Studio Card** in the app with a pulsing status beacon, live shade preview, **`10-Bar Gauge` vs `Minimal Bar`** style switcher, **`Preview` in Shade** test button, and a prominent **Enable / Disable Live Status & Notification** button.
  - Custom collapsed & expanded `DecoratedCustomViewStyle` notification banner with a 10-segment dynamic Material You power gauge, `mA · V` & `Peak W` telemetry, and lock-screen quick actions (**`⚡ Extreme`** toggle + **`Turn Off Live Status`**).
  - Disabling Live Status immediately removes the notification and stops background streaming completely.
- **Circular `1×1` Speedometer Dial + 4 Responsive Sizes**:
  - **1×1 Circle Dial (`1×1`)**: Floating `1:1` round Material You chronograph dial with a 12-segment `270°` radial speedometer arc, center tabular `W` readout, glowing Extreme Turbo ring, and a 6-o'clock `⚡ W` / `MAX W` Extreme Charging toggle pill.
  - **Compact Pill (`2×1`)**: Bolt badge + tabular `W` readout + speed tier tag + `⚡` / `MAX` toggle.
  - **Wide Bar (`3×1` / `4×1`)**: Hero `W` readout + `⚡ Boost` / `⚡ Extreme` button + dynamic tier pill + 10-segment Material You power gauge + `mA · V` & `Peak W`.
  - **Bento Card (`2×2` / `3×2`)**: Large editorial `42sp` `W` readout + Extreme toggle + 10-segment power gauge + tonal electrical strip.
- **⚡ Extreme Charging Mode**:
  - One-tap toggle directly on every home screen widget, lock-screen notification, and inside the app.
  - Activates **1-second turbo telemetry**, lights up the glowing tertiary **Turbo Ring** & twin-bolt `⚡⚡` crest, optionally auto-dims display heat/drain (`2.5–4.5 W` saved while charging, automatically restored on unplug), and includes a **1-tap OEM Hardware Boost Settings launcher** (Xiaomi/HyperOS *Boost Charging Speed*, Samsung *Super Fast Charging*, OnePlus/OPPO/Realme *Smart Rapid Charging*, and Android *Charging Optimization*).
- **0% Unplugged Battery Drain**: Runs **only while plugged in and the screen is on**, pauses immediately when the screen turns off, and shuts down completely the instant you unplug your phone.

## Build From Source (Android Studio)

1. Open this repository in **Android Studio Ladybug (or newer)**.
2. Let Gradle sync automatically (uses Gradle `8.10.2` and JDK `17`).
3. Connect your Android phone with USB Debugging enabled and click **Run (`▶`)**.
