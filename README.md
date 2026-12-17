# WattPulse — Dynamic Material You Charging Speed Widget

A lightweight Android app and home screen widget focused **exclusively on phone charging speed** (`W`, `mA`, `V`, and session peak `W`) with native Android 12–15 **Material You dynamic wallpaper theming** and a dedicated **`1×1` grid tile**.

## Download APK (Direct Install)

Tap below on your Android phone to download the ready-to-install `.apk` directly from GitHub Releases (no zip extraction needed):

- **[Download WattPulse.apk (Latest Release)](https://github.com/fbmeylis/WattPulse/releases/latest/download/WattPulse.apk)**
- [View All Releases (`v1.0.0`)](https://github.com/fbmeylis/WattPulse/releases/latest)

## Highlights

- **Charging Speed Only**: Zero bloat — displays live charging power in Watts (`W`), current (`mA`), voltage (`V`), speed tier (`Slow`, `Charging`, `Fast Charge`, `Super Fast`, `Hyper Charge`), and session peak wattage.
- **True Material You Dynamic Theme**: Uses `@android:color/system_accent1_*`, `system_accent2_*`, `system_accent3_*`, and `system_neutral*` tokens (`values-v31` / `values-night-v31`) combined with `RemoteViews.setColor` resource binding so the Android Launcher resolves wallpaper palettes (`LocalWallpaperColors`) and Dark/Light switches live without stale colors. Includes an Android 13+ monochrome **Themed App Icon**.
- **Dedicated `1×1` Widget + 4 Responsive Sizes**: Pick either **WattPulse (`1×1`)** or **WattPulse (`3×1`)** from your launcher's widget picker, or resize freely across all 4 layouts:
  - **1×1 Grid Tile (`1×1`)**: Mini dynamic bolt header + auto-sized tabular `W` readout + 4-segment Material You speed bar.
  - **Compact Pill (`2×1`)**: Bolt badge + tabular `W` readout + speed tier tag.
  - **Wide Bar (`3×1` / `4×1`)**: Hero `W` readout + dynamic tier pill + 10-segment Material You power gauge + `mA · V` & `Peak W`.
  - **Bento Card (`2×2` / `3×2`)**: Large editorial `44sp` `W` readout + 10-segment power gauge + tonal electrical strip.
- **0% Unplugged Battery Drain**: The live 2-second monitor runs **only while plugged in and the screen is on**, pauses immediately when the screen turns off, and shuts down completely the instant you unplug your phone.
- **OEM Calibration**: Supports configurable gauge ceilings (`15 W`–`120 W`), **Dual-Cell (`2×`)** series battery packs (OnePlus / Oppo / Xiaomi fast charging), and `µA` / `mA` kernel current modes.

## Build From Source (Android Studio)

1. Open this repository in **Android Studio Ladybug (or newer)**.
2. Let Gradle sync automatically (uses Gradle `8.10.2` and JDK `17`).
3. Connect your Android phone with USB Debugging enabled and click **Run (`▶`)**.
