# Changelog

All notable changes to the FPS Meter project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [v4.8] - 2026-12-28

### Added
- Added App Only (default) and All Logs filter buttons in System Logs so you can view FPS Meter's own status logs without system noise, and promoted key status logs to Info level so they stay visible on devices that hide debug logs.

### Changed
- Grouped Overlay Settings into three pill tabs (FPS, Metrics, and Style) to reduce vertical scrolling when adjusting settings (there are too many overlay settings now, so grouping them into tabs makes them easier to manage).

---

## [v4.7] - 2026-12-26

### Added
- Added an in-app Check for Updates feature with Stable and Dev update channels, automatic update checks on launch, update notifications, and a scrollable release notes dialog (What's Changed and Known Issues) with a direct APK download button (GitHub builds only; F-Droid builds remain offline with no internet permission).
- Added Check Logs in Device Diagnostics to view the app's own system logs directly from Android's log buffer with search, level filters, copy, clear, and `.txt` file export.
- Added a CPU Clock (MHz) toggle in Display Elements to show or hide live CPU frequency on both the Default Pill and MSI Afterburner (RTSS) overlays, with 1-second caching to keep readings steady.

---

## [v4.6] - 2026-12-24

### Added
- Added Qualcomm KGSL `gpubusy` fallback support for live GPU load monitoring and Device Diagnostics on Snapdragon devices where `gpu_busy_percentage` and `devfreq/gpu_load` are restricted.

### Fixed
- Fixed saving a Game Analytics screenshot as a PDF failing with a "Software rendering doesn't support hardware bitmaps" error by converting hardware bitmaps to software format before export.

---

## [v4.5] - 2026-12-23

### Added
- Added a leaderboard view in the History tab with Avg FPS, Peak FPS, Playtime, and Recent sort chips, rank badges, and relative performance bars to compare how recorded games perform.

### Changed
- Made the Target Apps list in the Games tab collapsible and collapsed by default (auto-expanding when searching or selecting a filter chip) to avoid accidental taps near the bottom navigation bar.

### Fixed
- Fixed an issue where auto-recording stayed active even after turning off Auto-Record All or a game's individual recording toggle because an ongoing session was not ended when the toggle was disabled.

---

## [v4.4] - 2026-12-22

### Added
- Added a Game Analytics screenshot export with a scrollable Report Preview dialog to save the summary card and charts (excluding Recorded Sessions and Chart Settings) as an Image (PNG) or PDF.

### Fixed
- Fixed CPU, GPU, NPU, and SoC temperature readings dropping to `--°C` during heavy load (such as 90°C+ shader compilation) by keeping live critical and emergency Thermal HAL readings and adding a three-poll grace period for transient shell timeouts.
- Fixed the floating assistive bubble menu showing a stale previously recorded game name when switching to another game without recording enabled ([#85](https://github.com/rdevz-ph/FPS-Meter-Android/issues/85)).

---

## [v4.3] - 2026-12-21

### Added
- Added an optional Glass UI toggle (Settings > Theme > Glass UI) with real-time frosted backdrop blur on the floating navigation bar, Android 12+ blur on dialogs and the assistive bubble menu, frosted glass styling on the floating overlay and bubble, and automatic switching to the glass app icon.
- Added optional NPU temperature monitoring (using Android Thermal HAL and sysfs fallback) for the Pill and RTSS overlays, Metric Labels, and Device Diagnostics ([#76](https://github.com/rdevz-ph/FPS-Meter-Android/issues/76)).

### Changed
- Redesigned the app icon without the FPS text and updated the splash screen to display the app icon.
- Arranged the Display Elements metric toggles into a compact 3x3 grid of selectable toggle chips.

### Fixed
- Fixed status bar and navigation bar icons staying the wrong color when the selected in-app Light or Dark theme differs from the system theme.

---

## [v4.2] - 2026-12-21

### Changed
- Moved the Check for Updates, Official Website, and Developer cards from the Meter tab into a Check for Updates dialog in the top-right overflow menu.
- Moved the How it works card from the Meter tab into the About dialog and made the Core Capabilities section collapsible.

### Fixed
- Fixed Shizuku `BinderProxyMapSizeException` crashes during long sessions by checking the Shizuku process with `alive()` so a single persistent shell process is actually reused without leaking Binder proxies ([#96](https://github.com/rdevz-ph/FPS-Meter-Android/issues/96)).
- Fixed the top-left back button showing on the Quick Setup screen during first launch while keeping it visible when opened manually.

---

## [v4.1] - 2026-12-19

### Added
- Added a Quick Setup wizard screen and unrestricted background usage permission request so you can configure all required and optional permissions in one place.
- Added Metric Labels toggles (a global switch plus individual FPS, MS, CPU, GPU, SOC, BAT, RAM, and SWP chips) to hide metric labels on both the Pill and RTSS overlays ([#92](https://github.com/rdevz-ph/FPS-Meter-Android/issues/92)).
- Added a collapsible Chart Settings section on the Meter tab and in Game Analytics to choose which metrics are recorded and which metrics are shown on the chart ([#72](https://github.com/rdevz-ph/FPS-Meter-Android/issues/72)).
- Added Power (W), CPU Load (%), and GPU Load (%) time-series recording, chart curves, tooltip readouts, and CSV export columns ([#72](https://github.com/rdevz-ph/FPS-Meter-Android/issues/72)).
- Added long-press multi-session selection in Game Analytics so you can combine and inspect multiple recorded sessions together ([#72](https://github.com/rdevz-ph/FPS-Meter-Android/issues/72)).

### Fixed
- Fixed double-tapping the overlay stats stopping after hiding the floating bubble from the bubble menu and reopening the overlay from the notification ([#70](https://github.com/rdevz-ph/FPS-Meter-Android/issues/70)).
- Fixed the Game Analytics graph touch scrubber so dragging maps accurately to the chart position, and sorted combined sessions chronologically from oldest to newest ([#72](https://github.com/rdevz-ph/FPS-Meter-Android/issues/72)).
- Fixed foreground service timeout crashes (`ForegroundServiceDidNotStartInTimeException`) by starting the foreground notification immediately and using `startService` for live setting updates ([#77](https://github.com/rdevz-ph/FPS-Meter-Android/issues/77), [#93](https://github.com/rdevz-ph/FPS-Meter-Android/issues/93), [#94](https://github.com/rdevz-ph/FPS-Meter-Android/issues/94)).
- ~~Fixed Shizuku `BinderProxyMapSizeException` crashes during long sessions by reusing a single persistent Shizuku shell process ([#95](https://github.com/rdevz-ph/FPS-Meter-Android/issues/95)).~~ (current fix didn't work, I will release a new version to fix this)
- Fixed `ActivityNotFoundException` crashes when opening external website links on devices without a default browser ([#91](https://github.com/rdevz-ph/FPS-Meter-Android/issues/91)).

---

## [v4.0] - 2026-11-24

### Added
- Added fixes for GPU load showing `--%` on Qualcomm Adreno devices in Root and Shizuku modes by reading KGSL busy percentage through privileged shell ([#69](https://github.com/rdevz-ph/FPS-Meter-Android/issues/69)).
- Added direct and privileged sysfs GPU load reading for MediaTek GED devices, falling back to dumpsys gpu only when sysfs is unavailable.
- Added fixes for inaccurate RAM readings showing 100% available and 0 GB used on custom ROMs and virtual memory setups by reading kernel memory info and preventing available memory from exceeding total memory ([#69](https://github.com/rdevz-ph/FPS-Meter-Android/issues/69)).
- Updated Device Diagnostics to detect and show direct sysfs GPU load readings for both MediaTek GED and Qualcomm KGSL hardware.

---

## [v3.9] - 2026-11-24

### Added
- Added CPU Load (%) and GPU Load (%) toggles in Display Elements to show live CPU utilization and GPU activity on both the Pill and RTSS overlays ([#59](https://github.com/rdevz-ph/FPS-Meter-Android/issues/59)).
- Added a Hide Floating Bubble button to the assistive popup menu so you can dismiss the floating assistive bubble and its dialog at the same time ([#67](https://github.com/rdevz-ph/FPS-Meter-Android/issues/67)).
- Added raw CPU and GPU load readings to Device Diagnostics and include them in diagnostic reports and exported thermal dumps.

---

## [v3.8] - 2026-11-22

### Added
- Added a bubble opacity slider under Floating Assistive Bubble in Quick Access settings to adjust the transparency of the floating on-screen bubble, including its inactive OFF state ([#65](https://github.com/rdevz-ph/FPS-Meter-Android/issues/65)).
- Added dynamic Celsius scale labels with degree symbols to the right vertical axis of the temperature chart in game analytics.

---

## [v3.7] - 2026-11-21

### Added
- Added a game analytics screen in History with a ten-metric summary card, an interactive framerate and temperature chart, and a frame time chart ([#62](https://github.com/rdevz-ph/FPS-Meter-Android/issues/62)).
- Added a CSV export button in game analytics to save performance records to local storage or share them with other applications.

### Fixed
- Fixed an issue where Magisk was misidentified as KernelSU due to version string matching.

---

## [v3.6] - 2026-11-16

### Added
- **Swap (Virtual RAM) Overlay**: Added a Swap (Virtual RAM) overlay toggle under the RAM Overlays section with usage percentage and GB or MB unit formatting ([#53](https://github.com/rdevz-ph/FPS-Meter-Android/issues/53)).
- **Root and Privileged Diagnostics**: Extended Device Diagnostics to show the active operating mode (Root vs Shizuku), detected root manager (KernelSU, APatch, Magisk, or SuperSU), su binary location, and version for easier debugging.

### Fixed
- **Root Detection on KernelSU and APatch**: Fixed root mode detection and switch lockout on KernelSU and APatch by inspecting mounts and requesting root execution directly.

---

## [v3.5] - 2026-11-16

### Added
- **Root Mode**: Added a Root Mode toggle in App Settings with automatic root binary detection, allowing rooted devices to run privileged SurfaceFlinger FPS and hardware thermals without Shizuku.
- **Dedicated RAM Overlays & Unit Selection**: Added a dedicated RAM Overlays section with separate toggles for Available RAM and Used RAM alongside their percentages, and an option to switch between GB and MB units.

### Fixed
- **Android 9 Text View Crash**: Fixed a crash on Android 9 caused by an unsupported text view method ([#52](https://github.com/rdevz-ph/FPS-Meter-Android/issues/52)).

---

## [v3.4] - 2026-11-13

### Added
- **Battery Current (mA) Toggle**: Added a Battery Current (mA) toggle under Battery Wattage in Overlay settings so you can hide the milliamperes value and show only watts.
- **Auto-Hide Bubble & Double-Tap Overlay**: Added an Auto-Hide Bubble & Double-Tap Overlay option under Floating Assistive Bubble in Settings to hide the green floating bubble while the overlay is visible and let you double-tap the stats overlay to collapse it back into the floating bubble.
- **Show Chip Name Toggle**: Added a Show Chip Name toggle below Overlay Style when RTSS is selected so you can hide the processor name header at the top of the overlay.

Requested in [#47](https://github.com/rdevz-ph/FPS-Meter-Android/issues/47).

---

## [v3.3] - 2026-11-11

### Added
- **SurfaceFlinger TimeStats Fallback**: Added SurfaceFlinger TimeStats fallback when Latency does not work, with an option in Overlay settings to force TimeStats directly.
- **Show FPS Toggle**: Added an option in Overlay settings to disable the FPS meter and automatically hide FPS provider settings, allowing users to show only hardware thermals, battery wattage, and RAM telemetry.

### Fixed
- **Single-Line Overlay Wrapping**: Fixed an issue where the single-line overlay wrapped onto a second line on tablets and wide displays ([#43](https://github.com/rdevz-ph/FPS-Meter-Android/issues/43)).

---

## [v3.2] - 2026-11-10

### Added
- **Battery Power Output (Watts and Current)**: Added an option in Overlay settings to show live power consumption in watts and charging or discharging current in milliamperes (for example, -0.7W (-70mA) during battery use or +2.5W (+650mA) while charging) ([#38](https://github.com/rdevz-ph/FPS-Meter-Android/issues/38)).
- **Battery Diagnostics Telemetry**: Added a snapshot of battery wattage, voltage, and raw current telemetry to Device Diagnostics and report exports.
- **Start on Boot**: Added a Start on Boot toggle under the Settings screen to automatically start the overlay when your device finishes powering on ([#42](https://github.com/rdevz-ph/FPS-Meter-Android/issues/42)).

### Fixed
- **Floating Toolbar Keyboard Overlap**: Fixed an issue where the bottom floating navigation toolbar remained visible and overlapped the on-screen keyboard while typing ([#41](https://github.com/rdevz-ph/FPS-Meter-Android/issues/41)).
- **In-Game Graphics API Switching**: Fixed an issue where games that switch dynamically between OpenGL and Vulkan (such as loading from game menus into 3D scenes) caused the FPS counter to stop updating.
- **Auto-Start Service Cleanup**: Turning off Auto-Start on Target Apps now automatically disables and clears the Accessibility Service when Shizuku is granted.

---

## [v3.1] - 2026-10-31

### Fixed
- **Floating Assistive Menu Landscape Crash**: Fixed a crash where tapping the floating assistive bubble while playing games in landscape mode threw an empty range error ([#30](https://github.com/rdevz-ph/FPS-Meter-Android/issues/30)).
- **Landscape Viewport Scrolling in Games and History**: Fixed an issue where the Games manager and History logs could not scroll when the phone was in landscape orientation.

---

## [v3.0] - 2026-10-16

### Added
- **MSI Afterburner Style (RTSS) Overlay**: Added a new hardware overlay layout inspired by MSI Afterburner (RTSS), accessible via the Overlay Style setting.
- **Hardware Telemetry Rows**: Added multi-row telemetry with distinct color tags for each hardware component:
  - Header: Detected processor or SoC model (such as MT6897).
  - GPU (Green): Real-time GPU temperature.
  - CPU (Sky Blue): CPU temperature and active clock frequency in MHz.
  - SOC (Electric Cyan): Dedicated system-on-chip temperature.
  - BAT (Amber Gold): Battery temperature and charge percentage.
  - RAM (Violet): Real-time available RAM in gigabytes and occupied percentage.
  - FPS (Salmon Coral): Frame rate, frame time in milliseconds, and detected graphics API.
- **System Font Integration**: The overlay text now follows your device's active system font in bold weight instead of forcing a fixed font family.

---

## [v2.9-hotfix] - 2026-10-15

### Fixed
- **Overlay Auto-Hide on App Resume**: Fixed an issue where the overlay briefly appeared and then stopped when returning to a target app or game from the home screen or recent apps screen.
- **OEM Game Sidebar Compatibility**: Prevented built-in game assistants and sidebars (such as Transsion Smart Panel, Xiaomi Game Turbo, Samsung Game Booster, and Oppo Game Space) from causing the overlay to auto-hide.
- **Google Play Games Popups**: Prevented Google Play Games sign-in notifications and account banners from stopping the overlay while playing a game.

> [!NOTE]
> These issues only affect the auto-start overlay feature via Accessibility Service. If you do not use auto-start, you can safely skip this update.

---

## [v2.9] - 2026-10-14

### Added
- **Accessibility Deadlock Recovery**: Added a force stop and reset guided flow to purge dead binders from Android system server when the accessibility service gets stuck in a disabled or crashed loop.
- **Dedicated App Info Shortcut**: Added an App Info button on the warning banner and malfunction dialog for quick manual force stop access on non-Shizuku setups.
- **One-Tap Shizuku Actions**: Turn on or restart the accessibility service with one tap using Shizuku.

### Fixed
- ~~**Auto-Start Overlay Reliability**: Resolved background overlay stopping issues during rapid app switching between configured games and apps.~~

---

## [v2.8] - 2026-10-12

### Added
- **Single-Line Overlay Mode**: Added a toggle in Overlay settings to display all performance, thermal, and RAM metrics on a single horizontal line, designed for tablets, wide screens, and landscape gaming.
- **Telegram Community Link**: Added direct Telegram community link in the Settings screen.

### Fixed
- **GPU Temperature Detection on Combined AP Sensors**: Verified and finalized the GPU temperature overlay fix for devices where the Android Thermal HAL reports combined Application Processor (AP) readings (such as the Samsung Galaxy Tab S9 Ultra, #13).

---

## [v2.8-beta] - 2026-10-11

### Added
- **Third-Line RAM Overlay**: Added real-time available memory in gigabytes alongside occupied RAM percentage on a third overlay line, with an in-app toggle and responsive preview.
- **Kernel Thermal Zones Dump**: Added an export tool in Device Diagnostics to dump raw Linux sysfs thermal zones and temperatures to a text file (.txt) with direct save, share, and copy options.
- **Linux Sysfs Thermal Fallback**: Added fallback sensor detection and merging for Adreno, Mali, and Exynos GPU hardware when the Android Thermal HAL lacks separate GPU nodes.

### Fixed
- **Missing GPU Temperature on Combined AP Sensors**: Initial attempt and test build for missing GPU temperature on devices with combined AP Thermal HAL sensors (#13).

---

## [v2.7] - 2026-10-07

### Added
- **In-App Changelog Bottom Sheet**: Added a Material 3 bottom sheet that automatically displays release highlights when the app opens after an update, with an expandable section for historical releases and manual access through the top overflow menu.
- **Dedicated Device Diagnostics Screen**: Added a diagnostics screen showing hardware specifications, thermal readings, battery health, and raw Shizuku command output.
- **One-Tap Diagnostic Reporting**: Added a button on the diagnostics screen to copy and report system information directly to GitHub issues.
- **Official Shizuku Branding**: Added the official Shizuku vector icon to the dashboard card.
- **Privacy Policy Link**: Added a direct link to the Privacy Policy in the Settings screen.

### Changed
- **Overlay Opacity Setting**: Updated the overlay opacity slider to adjust only text opacity, keeping the HUD background container consistent.

---

## [v2.6] - 2026-10-04

### Added
- **Scorecard Live Preview Dialog**: Added an interactive live preview dialog in History before sharing benchmark cards, displaying the generated dark-themed scorecard image with a one-tap Share button.
- **Floating Overlay Return to App**: Added a Return to App button on the floating assistive overlay quick menu, allowing users to quickly return to the main application with one tap while gaming.
- **GitHub Brand Icons**: Added official GitHub vector icon across the app, replacing placeholder icons in the Check for Updates card, Settings screen (GitHub & Community section header and Repository action row), and Developer card.
- **CI Status Badge**: Added live GitHub Actions Android CI workflow status badge to the README.

### Changed
- **Accessibility Service Configuration**: Set `android:canRetrieveWindowContent="false"` in the accessibility service configuration to avoid unnecessary window content retrieval permissions while keeping automatic foreground game detection intact.
- **Documentation**: Streamlined project features overview in README to avoid redundant sections.

---

## [v2.5] - 2026-10-04

### Added
- **Splash Screen Version & Build Indicator**: Added real-time version name and build number display (v2.5) anchored at the bottom of the startup splash screen with system navigation bar insets.

### Changed
- **Shizuku Provider Configuration**: Updated `ShizukuProvider` declaration in `AndroidManifest.xml` to follow current Shizuku API documentation.

---

## [v2.4] - 2026-10-03

### Added
- **Material 3 Expressive Floating Toolbar**: Modernized bottom navigation with a floating toolbar that sits directly above scrollable screen content with natural elevation and shadow effects.
- **Vibrant Floating Action Button**: Integrated an expressive action button with the floating toolbar to start and stop the overlay service directly from any tab.
- **R8 and ProGuard App Optimization**: Added minification, resource shrinking, and ProGuard optimization rules for the release build, reducing the release APK size from 11.1 MB to approximately 1.6 MB.
- **Debug Build Advisory Dialog**: Added an alert dialog when opening a debug build, informing users about the advantages of the optimized release build and linking directly to GitHub Releases.

### Changed
- **Full-Screen Scrolling**: Removed docked bottom bar constraints so lists and cards flow smoothly behind the floating toolbar.
- **Material 3 Library Upgrade**: Upgraded to Material 3 Expressive component APIs.

---

## [v2.3] - 2026-10-01

### Added
- **Internationalization (i18n) & Simplified Chinese Localization**: Extracted all user-facing strings into resource files and added comprehensive Simplified Chinese (`values-zh`) translations ([#12](https://github.com/rdevz-ph/FPS-Meter-Android/pull/12)). Special thanks to [@CH-Hu-Bill](https://github.com/CH-Hu-Bill).
- **In-App Language Switcher**: Added a dedicated Language section to the Settings screen with options for System Default, English, and Simplified Chinese (简体中文). Changing the language dynamically applies to the application and background service contexts (`attachBaseContext`) immediately.
- **Text Overflow & Layout Fixes**: Added single-line limits and ellipsis truncation across title bars and status labels, plus horizontal scrolling for session card chips in the History screen to prevent text clipping across languages.

---

## [v2.2] - 2026-09-22

### Added
- **Independent Overlay Background Opacity**: Configure the HUD background pill opacity (from 0% glass/transparent to 100% solid dark) independently from text and metrics ([#9](https://github.com/rdevz-ph/FPS-Meter-Android/issues/9)). Text remains 100% sharp, opaque, and legible regardless of background opacity level.
- **Dual Opacity Sliders**: Added separate "Opacity" (overall text transparency) and "Bg Opacity" (background pill transparency) controls directly in the Overlay Settings panel.
- **Games Screen Shimmer Skeleton Loading**: Integrated smooth animated shimmer skeleton placeholders that display while the installed launcher applications list is being loaded.
- **Lazy-Loaded App List**: Deferred querying installed launcher applications until the user switches to the Games tab, improving initial app startup performance.
- **Benchmark Scorecard Template Sharing**: Generate and share custom performance scorecard card images directly from individual History session cards via the Android Sharesheet, highlighting game icon, Average/Peak/Lowest FPS, session duration, device model, and performance tier.

---

## [v2.1] - 2026-09-21

### Added
- **Dark AMOLED Theme**: Pure pitch-black theme (`#000000`) specifically tailored for OLED and AMOLED displays to maximize contrast, reduce power consumption, and elevate visual immersion.
- **Dedicated Settings Screen**: Full-page Settings view with theme mode selection (System / Dark / Light), Dark AMOLED toggle switch, Dynamic Colors toggle (Android 12+), developer profile, and project links.
- **TopAppBar Overflow Menu**: Added top-bar options menu with About dialog, dedicated Settings screen navigation, and Support & Donation chooser.
- **Battery Percentage Overlay Metric**: Added real-time remaining battery percentage readout (`BAT xx%`) to the HUD overlay for fullscreen gaming sessions (as requested in [#7](https://github.com/rdevz-ph/FPS-Meter-Android/issues/7)).
- **Unified Battery Telemetry**: Automatically merges battery temperature and remaining charge percentage into a compact single indicator `BAT <temp> (<level>)` when both metrics are enabled.
- **Support & Donation Chooser**: Integrated dialog supporting Ko-fi (`romelbrosas`) and Buy Me a Coffee (`rdevzph`) platforms.

---

## [v2.0] - 2026-09-12

### Added
- **Auto-Record All Games (QoL Option)**: Added a master toggle on the Games screen to automatically record FPS performance sessions for any active game or launched app without requiring per-game list configuration.
- **Safety Confirmation Dialog**: An interactive confirmation notice dialog details background monitoring, session logging, and lightweight aggregation before activating universal recording.
- **Assistive Bubble Universal Mode**: The assistive floating bubble quick menu now immediately permits 1-tap recording for any active game without requiring prior per-game configuration when Auto-Record All is active.
- **Per-App Icons in History Screen**: Session cards in the History tab now display real application launcher icons loaded asynchronously with an in-memory LRU cache for stutter-free 60/120Hz scrolling.

### Changed
- **Streamlined Game List UI**: When Auto-Record All is enabled, individual per-game record dot buttons are automatically hidden to declutter the interface.
- **Dynamic Filter Chips & Hints**: Updated the Games screen filter chip to `Rec (All)` and helper text to `Checkbox = Auto-Start` when Auto-Record All is active.

---

## [v1.9] - 2026-09-09

### Added
- **Material 3 Bottom Navigation**: Redesigned core app navigation with Material 3 Navigation Bar featuring dedicated tabs: **Overlay** (appearance and live adjustments), **Games** (target games management and recording configuration), and **History** (FPS session logs).
- **Per-Game FPS Recording & Statistics**: Added optional, lightweight in-memory recording for selected games. Tracks average FPS, highest FPS, lowest FPS, and session duration without heavy sample-by-sample disk writes.
- **Dedicated FPS History Page**: Added a dedicated screen displaying stored game performance logs with statistics badges, date/time timestamps, single-session deletion with confirmation dialog, and clear all history functionality.
- **Floating Assistive Quick Menu**: The on-screen assistive bubble expands into a quick HUD menu allowing users to start/stop FPS recording and toggle HUD visibility directly inside games without leaving the active session.
- **Direct Game Launch Button**: Added a direct 1-tap launcher button (`PlayArrow`) beside each game item on the Games screen to launch games directly from FPS Meter.
- **Recording Protection Guard**: Blocks starting recording from the assistive overlay if the active game has not been explicitly enabled in the Games recording list, displaying a clean status indicator (`REC OFF` / `Recording Not Enabled`).

### Changed
- **Floating Assistive Bubble**: Upgraded from a simple toggle into an interactive in-game control hub. Clicking start/stop automatically dismisses the menu so in-game view remains clear and unobstructed.
- **Anti-Flicker Menu Updates**: Converted menu updates to in-place View property updates, eliminating WindowManager view churn and window flickering.
- **Touch Stability**: Removed outside-touch dismiss flags so automated touch tools (such as ZoneTouch Master) and fast-paced touch inputs do not accidentally hide the menu.

---

## [v1.8] - 2026-09-07

### Security & Privacy
- **Hardened Package Visibility**: Removed broad `android.permission.QUERY_ALL_PACKAGES` permission following the principle of least privilege. The app now relies exclusively on the targeted `<queries>` launcher-intent filter (`Intent.ACTION_MAIN` + `Intent.CATEGORY_LAUNCHER`) for discovering user-installed games and apps for Auto-start.
- **Permission Footprint Optimization**: Reduced app manifest permissions to the absolute minimum required for overlay display, accessibility detection, and optional Shizuku hardware telemetry.

### UI & Layout
- **Refined Footer & Developer Card Layout**: Tightened vertical spacing across the developer profile and action cards for a cohesive, balanced bottom sheet design.
- **Official Website Quick Access**: Added quick access to official project documentation, tutorials, and release guides directly from the app.

---

## [v1.7] - 2026-09-07

### Added
- **Dedicated CPU & GPU Temperature Telemetry**: Added independent switches in Display Settings to monitor CPU and GPU silicon temperatures individually on the overlay.
- **Adaptive Multi-Line Overlay Layout**: Intelligent layout scaling that maintains a sleek single-line pill for 1 to 3 active metrics, and automatically formats into 2 organized lines (Line 1: Performance metrics `FPS | VK/GL | MS`, Line 2: Thermal telemetry `CPU | GPU | SOC | BATT`) once 4 or more metrics are active.

### Fixed
- **Qualcomm Snapdragon SoC Temperature Accuracy**: Resolved an issue on Qualcomm devices (e.g., Snapdragon 865) where the kernel `soc` thermal zone mirrored PMIC battery charge percentage rather than actual silicon temperature. The thermal engine now reads active `cpu-*-usr` and `gpuss-*-usr` zones, calculating the true hotspot peak as `max(CPU, GPU)`.
- **Cross-Vendor Thermal Compatibility**: Verified hardware thermal polling across both Qualcomm Snapdragon and MediaTek Dimensity platforms without regressions.

---

## [v1.6] - 2026-09-06

### Added
- **Real-Time SoC Temperature Monitoring**: Added hardware chip temperature monitoring querying Android Thermal HAL (`dumpsys thermalservice`) and sysfs zones via Shizuku privileged shell access to display live CPU/GPU/SoC thermals during gameplay.
- **Independent Temperature Settings**: Added distinct toggles for Battery Temp and SoC Temp in the overlay settings panel.
- **Dual Temperature Overlay Layout**: Streamlined overlay labeling to display `TEMP (BATT)` and `TEMP (SOC)` when single, and compact `BATT` and `SOC` tags when both are enabled.
- **Single-Line Layout Constraint**: Enforced single-line rendering on the overlay pill to prevent multi-line wrapping in landscape orientation.
- **Built-in Crash Reporter & Exception Handler**: Added an isolated crash activity (`:crash` process) and global exception handler featuring one-tap report copying, system share sheet export, direct GitHub issue filing with pre-formatted Markdown telemetry, and clean app restart.

### Fixed
- **Overlay Initialization Safety**: Resolved an `UninitializedPropertyAccessException` in `FpsOverlayService` during app upgrades and cold starts by guarding `overlayView` access before view inflation.

---

## [v1.5] - 2026-09-02

### Added
- **Fastlane Metadata Structure**: Added structured fastlane metadata and full historical changelogs (1 to 6) in `fastlane/metadata/android/en-US/` for F-Droid repository indexing.

### Changed
- **Updated Shizuku Documentation**: Clarified Shizuku integration in app settings to highlight privileged real game FPS monitoring via SurfaceFlinger alongside permission management.
- **Gradle Build Compliance**: Removed the `foojay-resolver` plugin from `settings.gradle.kts` to comply with F-Droid offline build and reproducibility standards.

---

## [v1.4] - 2026-09-02

### Added
- **SurfaceFlinger Game FPS Provider**: Added privileged frame monitoring using Shizuku to inspect compositor layers and sample real frame presentation buffers directly from active game `SurfaceView` buffer queues.
- **FPS Provider Setting**: Added the ability to choose how FPS is measured:
  - **Choreographer (Default)**: Measures display vsync timing with minimal overhead for standard UI monitoring.
  - **SurfaceFlinger**: Measures true game rendering frame rates using Shizuku privileged shell access.
- **Automatic Graphics API Detection**: Dynamically inspects the foreground game rendering pipeline via system GPU telemetry and dumpsys metrics to detect whether the game runs on Vulkan or OpenGL ES.
- **Graphics API Overlay Badge**: Optional on-screen `[VK]` or `[GL]` badge displayed on the overlay pill next to the FPS value when SurfaceFlinger mode is active.
- **Self-Healing Layer Recovery**: Automated active layer invalidation and presentation timestamp resynchronization to prevent 0 FPS stalls during game switches and splash screen transitions.
- **Graceful Fallback Mechanism**: Automatically falls back to Choreographer measurement if Shizuku is unavailable, permissions are revoked, or the target game is minimized.
- **Dynamic Shizuku Requirement Handling**: SurfaceFlinger option dynamically enables when Shizuku is installed and running with permissions granted; otherwise, displays a clear requirement indicator.
- **Troubleshooting Documentation**: Added a dedicated setup guide for Play Protect installation prompts and Android 13+ restricted settings.

---

## [v1.3] - 2026-08-23

### Added
- **2-Color Precision Tachometer Icon**: Minimalist, high-contrast 2-color app icon in Obsidian Slate (`#0F141C`) and Electric Mint (`#00E676`) with mathematical centering across all launcher densities.
- **Quick Settings Panel Tile (`TileService`)**: Status bar tile allowing users to toggle the FPS overlay on or off instantly from inside any game or app without switching tasks.
- **Floating Assistive Quick-Toggle Bubble**: Draggable on-screen floating bubble that stays above apps for 1-tap show/hide of the FPS counter with smooth edge-snapping.
- **Auto On/Off per App (`AccessibilityService`)**: Automatically activates the overlay when designated target games or apps launch and stops it when closed.
- **Target Game and App Selector**: Searchable in-app dialog with filter chips (All, User Apps, Selected) to configure auto-start targets.
- **Immediate `onResume` Accessibility Detection**: Instantly detects accessibility permission grant upon returning from Android Settings without requiring an app restart.
- **Enhanced Notification Controls**: Added interactive **Hide / Show** and **Stop** action buttons directly inside the persistent notification shade.
- **Full Package Visibility Support**: Added `QUERY_ALL_PACKAGES` permission to discover and list all user-installed games in the app selector.

### Changed
- Refined dynamic color coding thresholds to include green, yellow, orange, and red states.

---

## [v1.2] - 2026-07-15

### Added
- **Persistent Storage via SharedPreferences**: Saves and restores overlay settings (text color, size, opacity, metric visibility choices, preset positioning, and manual drag coordinates) across app and service restarts.
- **Reset Settings Option**: Added a Reset Settings button under overlay controls accompanied by a confirmation dialog to restore defaults.
- **Interactive Updates Card Footer**: Added footer in the main settings screen displaying the installed application version and update status.

### Changed
- Refined visual alignments and centered layouts across settings cards.

---

## [v1.1] - 2026-07-13

### Added
- **Automatic Overlay Permission Detection**: Automatically detects when the `SYSTEM_ALERT_WINDOW` permission has been granted upon returning to the app without requiring an app restart.

### Changed
- Cleaned codebase and removed unused extractor files.
- Automated CI release workflow with custom tag and release note support.

---

## [v1.0] - 2026-04-18

### Added
- **Initial Release**: Lightweight, high-performance real-time FPS monitoring overlay for Android inspired by Samsung Perf Z.
- **Choreographer FPS Engine**: Display vsync frame timing measurement with low CPU and battery overhead.
- **Real-Time Telemetry**: Live FPS counter, frame time in milliseconds (MS), and battery temperature in Celsius (TEMP).
- **Samsung Perf Z Style Overlay**: Compact horizontal pill-shaped layout with cyan labels, white values, and pipe separators.
- **Dynamic Performance Color Coding**: Color-coded FPS display based on performance thresholds (green, yellow, red).
- **Custom Positioning**: Six preset screen positions (top/bottom left/center/right) with freehand drag-and-drop repositioning.
- **Customizable Appearance**: Light and dark mode themes, adjustable overlay scale/text size, and background opacity controls.
- **Optional Shizuku Integration**: One-tap automated permission grant for overlay display without manual adb commands.

---

[v4.8]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.8
[v4.7]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.7
[v4.6]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.6
[v4.5]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.5
[v4.4]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.4
[v4.3]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.3
[v4.2]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.2
[v4.1]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.1
[v4.0]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v4.0
[v3.9]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.9
[v3.8]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.8
[v3.7]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.7
[v3.6]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.6
[v3.5]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.5
[v3.4]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.4
[v3.3]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.3
[v3.2]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.2
[v3.1]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.1
[v3.0]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v3.0
[v2.9-hotfix]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.9-hotfix
[v2.9]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.9
[v2.8]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.8
[v2.8-beta]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.8-beta
[v2.7]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.7
[v2.6]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.6
[v2.5]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.5
[v2.4]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.4
[v2.3]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.3
[v2.2]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.2
[v2.1]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.1
[v2.0]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v2.0
[v1.9]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.9
[v1.8]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.8
[v1.7]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.7
[v1.6]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.6
[v1.5]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.5
[v1.4]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.4
[v1.3]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.3
[v1.2]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.2
[v1.1]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.1
[v1.0]: https://github.com/rdevz-ph/FPS-Meter-Android/releases/tag/v1.0
