# 🌙 Night Dimmer (Sleep Button) – Android App

A persistent floating button designed for **Android car radios / head units** that darkens your display at night below the hardware minimum brightness, **without putting the radio to sleep or locking the screen**.

---

## Download

Grab the latest APK from [Releases](https://github.com/MelchnerRoman/SleepButton/releases/latest) (no need to build from source). Sideload it on your Android head unit.

---

## Why this exists

Aftermarket Android car head units (Allwinner, TS10/Topway, FYT/Joying/TEYES, Rockchip PX5/PX6, etc.) have two common issues:
1. **The minimum screen brightness is blinding at night**: Even at 0% in Android settings, cheap LCD panels remain painfully bright in an unlit vehicle cabin.
2. **Locking or sleeping breaks the head unit**: Car radios don't have physical power/wake buttons. Standard Android screen lock (`lockScreen()`) or forcing hardware backlight to zero powers down the touch digitizer, making it impossible to wake the screen back up by tapping.

**Night Dimmer solves this cleanly:**
- Draws a software dimming filter directly over the screen via a `WindowManager` overlay.
- Never puts the Android system to sleep.
- Never powers down the hardware backlight or touch digitizer.
- Audio (Radio, Spotify) and navigation (Google Maps, Waze) keep running smoothly without interruption.

---

## Features

- **🌙 Floating Toggle Button** – Always accessible, draggable, snaps to screen edges and remembers its position across restarts. Single tap toggles night mode. Button icon turns into ☀️ when dimming is active.
- **🕒 Auto Night Schedule (Winter & Twilight)**:
  - Automatically dims the display at sunset and restores normal brightness at sunrise, using real solar calculations for the current date.
  - Works out of the box from your **timezone** (uses the coordinates of the timezone's main city).
  - Tap **Use my location** once for exact times where you actually drive. The position is read once, rounded to ~11 km and stored on the device only; the app has no internet access.
  - Shows today's calculated schedule directly in the settings UI.
  - **Manual offsets**: shift the dusk and dawn times independently by up to ±2 hours (15-minute steps), e.g. to dim a little before sunset.
  - Manual taps on the floating button always take precedence and are respected until the next scheduled transition.
- **2 Dimming Modes**:
  1. **Night Dimmer (Touch-Through) [Default & Recommended]**:
     - Dims the screen below minimum brightness.
     - **Touches pass directly through** to Google Maps, music, and your car launcher (`FLAG_NOT_TOUCHABLE`).
     - Tap the floating button anytime to toggle night mode on/off.
  2. **Screen Blackout (Tap to Wake)**:
     - Darkens the entire display like a screensaver.
     - **Tap anywhere on the screen** to instantly restore normal brightness.
     - Because hardware backlight is not killed, touch response is immediate and 100% reliable.
- **Customizable Darkness**: Slider from 15% to 95% with quick presets:
  - **50% Mild**
  - **75% Night Drive (Recommended)**
  - **90% Deep Dark**
- **Notification Quick Toggle**: Toggle night mode or stop the service right from your car radio's pull-down status bar.
- **Auto-start on boot & Quickboot**: Starts automatically on cold boot (`BOOT_COMPLETED`) as well as MediaTek ignition resume (`QUICKBOOT_POWERON`).
- **No Accessibility Service required**: Only requires the standard "Draw over other apps" (Overlay) permission.

---

## Requirements

- Android 8.0+ (API 26+)
- One required permission: **Draw Over Other Apps** (`SYSTEM_ALERT_WINDOW`)
- Optional: **Location**, only if you tap *Use my location* for exact sunset/sunrise times

---

## Project Structure

```
app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── java/com/sleepbutton/app/
│   │   ├── MainActivity.kt          ← Setup, darkness slider & schedule UI
│   │   ├── FloatingButtonService.kt ← Foreground overlay service & dimmer filter
│   │   ├── SeasonalSchedule.kt      ← Sunrise/sunset calculator (location or timezone)
│   │   ├── ZoneCoordinates.kt       ← Timezone → coordinates table (from tz database)
│   │   └── BootReceiver.kt          ← Auto-start for BOOT_COMPLETED & QUICKBOOT_POWERON
│   └── res/
│       ├── layout/
│       │   ├── activity_main.xml
│       │   └── layout_float_button.xml
│       └── drawable/
│           ├── ic_sleep.xml          ← Moon icon
│           └── ic_sun.xml            ← Sun icon (shown when dimmed)
└── test/
    └── java/com/sleepbutton/app/
        └── SeasonalScheduleTest.kt   ← Winter & summer schedule unit tests
```

---

## Setup (in the app)

1. Open the app and grant **Draw Over Other Apps** permission.
2. Choose your preferred darkness level (75% recommended for night driving).
3. Optionally enable **Auto Night Schedule (Winter & Twilight)** for automatic sunset-to-sunrise dimming.
4. Tap **Start Floating Dimmer**.
5. Drag the 🌙 button to your preferred corner. Tap it anytime while driving to toggle night mode.

---

## Build Instructions

### Command line
```bash
./gradlew test assembleDebug
# APK output: app/build/outputs/apk/debug/app-debug.apk
```

---

## License

GPL-3.0 – see [LICENSE](LICENSE).
