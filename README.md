<div align="center">

  <img src="./icon/icon.png" width="120" height="120" alt="FPS Meter Icon" />

  # FPS Meter

  [![Release Build CI](https://img.shields.io/github/actions/workflow/status/rdevz-ph/FPS-Meter-Android/release.yml?label=Release%20Build%20CI&style=for-the-badge&logo=github&logoColor=white)](https://github.com/rdevz-ph/FPS-Meter-Android/actions/workflows/release.yml)
  [![Unit Tests](https://img.shields.io/github/actions/workflow/status/rdevz-ph/FPS-Meter-Android/test.yml?label=Unit%20Tests&style=for-the-badge&logo=github&logoColor=white)](https://github.com/rdevz-ph/FPS-Meter-Android/actions/workflows/test.yml)
  [![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://android.com)
  [![License](https://img.shields.io/badge/license-MIT-4f46e5?style=for-the-badge)](./LICENSE)
  [![Version](https://img.shields.io/badge/version-5.0-f59e0b?style=for-the-badge)](https://github.com/rdevz-ph/FPS-Meter-Android/releases/latest)
  [![Downloads](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fmy-release-badge-api.netlify.app%2Fapi%2Fbadge%3Fowner%3Drdevz-ph%26repo%3DFPS-Meter-Android%26mode%3Djson&query=%24.downloads&label=downloads&color=2563eb&style=for-the-badge)](https://github.com/rdevz-ph/FPS-Meter-Android/releases)
  [![Telegram](https://img.shields.io/badge/Telegram-@fpsmeterandroid-24A1DE?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/fpsmeterandroid)
  [![F-Droid](https://img.shields.io/f-droid/v/com.rdevzph.fpsmeter?style=for-the-badge&logo=f-droid&logoColor=white)](https://f-droid.org/en/packages/com.rdevzph.fpsmeter/)
  [![Website](https://img.shields.io/badge/Website-Live%20Showcase-00e676?style=for-the-badge&logo=googlechrome&logoColor=white)](https://rdevz-ph.github.io/FPS-Meter-Android/)
  [![Crowdin](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fbadges.crowdin.net%2Ffps-meter-android%2Flocalized.svg&query=%2F%2F*%5Blocal-name()%3D'text'%5D%5B4%5D&suffix=%20translated&label=Crowdin&color=2E3340&style=for-the-badge&logo=crowdin&logoColor=white)](https://crowdin.com/project/fps-meter-android)
  [![Privacy Policy](https://img.shields.io/badge/Privacy-Offline%20First-00e5ff?style=for-the-badge)](https://rdevz-ph.github.io/FPS-Meter-Android/privacy.html)

  <p align="center">
    A high-performance, lightweight FPS monitoring tool for Android. This application provides real-time frame rate overlays inspired by Samsung Perf Z and MSI Afterburner Style (RTSS) telemetry, offering a clean monitoring experience for mobile gaming and performance testing.
  </p>

</div>

## How It Works and Its Features

> [!NOTE]
> Here is a high-level overview of how the application operates:
> - **FPS Measurement Providers**:
>   - **Choreographer (Default)**: Uses Android's `Choreographer` API to receive frame callbacks, measuring elapsed time to calculate real-time frames per second (FPS). Frame time (MS) is derived directly from this rate.
>   - **SurfaceFlinger (Game FPS via Shizuku)**: Connects to Android's compositor via privileged Shizuku shell commands to measure real game frame presentation buffers from active `SurfaceView` buffer queues.
> - **Automatic Graphics API Detection**: Automatically detects whether the foreground game is rendering with **Vulkan** or **OpenGL ES** (tested on games such as Genshin Impact and Wuthering Waves) using system GPU telemetry (`dumpsys gpu` and `dumpsys gfxinfo`), adapting the measurement method accordingly.
> - **Hardware & Battery Telemetry**:
>   - **Battery Temperature, Level & Power Output (`BAT`)**: Uses a dynamic `BroadcastReceiver` for `Intent.ACTION_BATTERY_CHANGED` to monitor real-time battery temperature, charge percentage (`BAT xx%`), and live power in watts alongside current in milliamperes (e.g. `BAT 38°C (85%) -2.4W (-600mA)`).
>   - **SoC, CPU, GPU & Optional NPU Temps (`SOC`, `CPU`, `GPU`, `NPU`)**: Queries Android's Thermal HAL (`dumpsys thermalservice`) and Linux sysfs thermal zones (`cpu-*-usr`, `gpuss-*-usr`, `nsp*`) via Shizuku or optional Root access to monitor accurate live silicon hotspot, individual CPU core, GPU, and NPU temperatures on supported devices across Qualcomm Snapdragon and MediaTek platforms.
> - **Customizable Overlay Styles**: Switch between three layouts: **Default** (compact pill or multi-line card), **MSI Afterburner Style (RTSS)** (multi-row hardware telemetry with processor model and color-coded sensors), and **Chart** (live rolling FPS history graph with an optional separate draggable circular CPU/GPU load overlay).
> - **Adaptive Dynamic Layout**: Automatically presents a clean single-line pill when 1 to 3 metrics are enabled, and organizes into a structured two-line layout (Line 1: Performance metrics, Line 2: Temperatures) when 4 or more metrics are active.
> - **Material 3 Navigation & Dedicated Screens**: Modern navigation featuring Overlay settings, Games manager with 1-tap game launching, and dedicated FPS session History with per-app launcher icons.
> - **Universal Auto-Record & Per-Game Recording**: Choose between universal automated session recording for all active games or per-app configuration, aggregating average, min, and max FPS and duration with zero sample-by-sample disk overhead.
> - **Floating Assistive Bubble & Quick Menu**: Provides an optional draggable floating on-screen bubble (`FloatingToggleButton`) that expands into a quick HUD menu to start/stop game FPS recording, toggle overlay visibility, and return to the app from inside any active game.
> - **Start on Boot**: Automatically launch the overlay when your device finishes powering on, configurable under Settings.
> - **Quick Settings Panel Tile**: Exposes an Android `TileService` (`FpsTileService`) that allows 1-tap toggling of the FPS overlay directly from the notification pull-down shade without opening the main app.
> - **Auto On/Off Game Detection**: An optional `AccessibilityService` (`FpsAccessibilityService`) monitors foreground window state changes to automatically activate the overlay when designated target games/apps launch and stop when exited. Turning off auto-start automatically stops the service when Shizuku is granted.
> - **Interaction & Dragging**: Tracks touch gestures using an `OnTouchListener` to support real-time dragging. The updated layout coordinates are saved in `SharedPreferences` on gesture completion to persist the custom location.
> - **Shizuku Integration**: Provides privileged shell operations to grant overlay permissions without manual settings navigation, and to sample SurfaceFlinger compositor buffers for actual game FPS.

## Download

<p align="center">
  <a href="https://github.com/rdevz-ph/FPS-Meter-Android/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/master/get-it-on-github.png" alt="Get it on GitHub" height="65" /></a>
  &nbsp;&nbsp;
  <a href="https://f-droid.org/en/packages/com.rdevzph.fpsmeter/"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="65" /></a>
  &nbsp;&nbsp;
  <a href="https://t.me/fpsmeterandroid"><img src="./docs/assets/get-it-on-telegram.png" alt="Get it on Telegram" height="65" /></a>
  &nbsp;&nbsp;
  <a href="https://awesome-shizuku.vercel.app/apps/fps-meter-android"><img src="https://awesome-shizuku.vercel.app/get-it-on-shizustore.png" alt="Get it on ShizuStore" height="65" /></a>
</p>

> [!NOTE]
> **Important Notes:**
> 1. The F-Droid build is signed with F-Droid's official keys instead of mine. If you want to switch to the F-Droid build, you must first uninstall your existing version from GitHub.
> 2. Updates on F-Droid usually take longer to publish because of their build queue. You do not need to switch if you prefer faster updates directly from GitHub releases.

Visit the [Official Website & Showcase](https://rdevz-ph.github.io/FPS-Meter-Android/) to explore interactive features, test screenshots, and view full release changelogs. You can also navigate directly to the [Releases](https://github.com/rdevz-ph/FPS-Meter-Android/releases) page to download the latest APK, install via [F-Droid](https://f-droid.org/en/packages/com.rdevzph.fpsmeter/), join the [Telegram Channel](https://t.me/fpsmeterandroid) (@fpsmeterandroid) for instant release APK updates, or install and receive automated updates via [ShizuStore](https://awesome-shizuku.vercel.app/apps/fps-meter-android). For troubleshooting installation issues (Google Play Protect) or Android 13+ permission restrictions, check out the [Troubleshooting and Setup Guide](./tutorials/README.md).

## Screenshots

### Application Interface
| Meter & Telemetry | Games & Auto-Recording | Performance History Logs | Game Performance Analytics | Application Settings |
|:-----------------:|:----------------------:|:------------------------:|:--------------------------:|:--------------------:|
| ![Meter & Telemetry](./screenshots/Screenshot_1.jpg) | ![Games & Auto-Recording](./screenshots/Screenshot_2.jpg) | ![Performance History Logs](./screenshots/3.8/3.8_history_screen.jpg) | ![Game Performance Analytics](./screenshots/3.8/3.8_analytics_screen.jpg) | ![Application Settings](./screenshots/Screenshot_4.jpg) |

> [!TIP]
> You can customize the interface appearance under App Theme in Settings. Choose between Follow System, Dark, and Light modes, toggle pure black for AMOLED displays, or enable Dynamic Color to adapt UI accents to your device wallpaper.

### Overlay Styles
| Overlay Style Setting | Default Style | MSI Afterburner Style (RTSS) | Chart & Circular CPU/GPU Load |
|:---------------------:|:-------------:|:----------------------------:|:-----------------------------:|
| ![Overlay Style Setting](./screenshots/overlay-styles/overlay-style-selector.png) | ![Default Overlay Style](./screenshots/overlay-styles/style-default.png) | ![MSI Afterburner Style (RTSS)](./screenshots/overlay-styles/style-rtss.png) | ![Chart Overlay Style](./screenshots/overlay-styles/style-chart.png) |

### In-Game Performance Testing
| OpenGL ES `[GL]` | Vulkan `[VK]` |
|:----------------:|:-------------:|
| ![OpenGL ES Test](./screenshots/game_screenshot_gl.jpg) | ![Vulkan Test](./screenshots/game_screenshot_vk.jpg) |

## Requirements
- Android 8.0+ (API 26)
- Overlay Permission (SYSTEM_ALERT_WINDOW)
- Shizuku (optional, required for SurfaceFlinger real game FPS mode)

For details on known Android system behaviors and non-root hardware limitations, see [Known Issues and Limitations](KNOWN_ISSUES_AND_LIMITATIONS.md).

## Developer
Built by **Romel** ([@rdevz-ph](https://github.com/rdevz-ph))
- Portfolio: [https://romel-portfolio.vercel.app/](https://romel-portfolio.vercel.app/)

## Privacy Policy
FPS Meter Android is offline-first and does not collect, monitor, or transmit any personal data. F-Droid builds have no internet permission and operate completely offline, while GitHub builds include an optional in-app update checker that only contacts GitHub Releases to check for new versions. You can read the full policy at [Privacy Policy](https://rdevz-ph.github.io/FPS-Meter-Android/privacy.html).

## Contributing

Contributions are always welcome. Check out our [Contributing Guide](CONTRIBUTING.md) to get started.

### Translations

<a href="https://crowdin.com/project/fps-meter-android"><img src="https://badges.crowdin.net/badge/dark/crowdin-on-light.png" alt="Translated with Crowdin" height="44" /></a>

Help translate FPS Meter into your language on [Crowdin](https://crowdin.com/project/fps-meter-android). If you prefer translating manually via pull request or issue, see the [Translation Guide and Template](TRANSLATION_TEMPLATE.md).

## License

This project is licensed under the [MIT License](LICENSE).