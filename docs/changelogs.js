// External changelogs data source (preserves index.html cleanliness and file:// offline support)
window.CHANGELOGS_TEXT = `## Version 5.0 | Latest Release | January 2, 2027
- Revamped the Target Apps list in the Games tab with app icons on every card, Auto and Rec status badges, and a cleaner per-app menu (Auto Start, Auto Record, and Launch) instead of inline checkboxes and buttons.
- Made the Separate CPU/GPU Load Overlay toggle available for all overlay styles (Default, RTSS, and Chart) with live preview support.
- Minor UI improvements and fixes.

## Version 4.9 | December 30, 2026
- Added a new Chart overlay style (Overlay Settings > Style > Chart) with a live rolling FPS history graph, optional hardware metrics below the chart, and a separate draggable circular CPU/GPU load overlay (with a toggle to show CPU/GPU load inline instead).
- Added Filipino language support in Settings > App Language with full app translations. Want to see your own language supported? Contribute translations on [Crowdin](https://crowdin.com/project/fps-meter-android).

## Version 4.8 | December 28, 2026
- Grouped Overlay Settings into three pill tabs (FPS, Metrics, and Style) to reduce vertical scrolling when adjusting settings (there are too many overlay settings now, so grouping them into tabs makes them easier to manage).
- Added App Only (default) and All Logs filter buttons in System Logs so you can view FPS Meter's own status logs without system noise, and promoted key status logs to Info level so they stay visible on devices that hide debug logs.

## Version 4.7 | December 26, 2026
- Added an in-app Check for Updates feature with Stable and Dev update channels, automatic update checks on launch, update notifications, and a scrollable release notes dialog with a direct APK download button (GitHub builds only; F-Droid builds remain offline).
- Added Check Logs in Device Diagnostics to view the app's own system logs directly from Android's log buffer with search, level filters, copy, clear, and .txt export.
- Added a CPU Clock (MHz) toggle in Display Elements to show or hide live CPU frequency on both the Default Pill and MSI Afterburner (RTSS) overlays, with 1-second caching for steady readings.

## Version 4.6 | December 24, 2026
- Added Qualcomm KGSL gpubusy fallback support for live GPU load monitoring and Device Diagnostics on Snapdragon devices where gpu_busy_percentage and devfreq/gpu_load are restricted.
- Fixed saving a Game Analytics screenshot as a PDF failing with a "Software rendering doesn't support hardware bitmaps" error by converting hardware bitmaps to software format before export.

## Version 4.5 | December 23, 2026
- Added a leaderboard view in the History tab with Avg FPS, Peak FPS, Playtime, and Recent sort chips, rank badges, and relative performance bars.
- Made the Target Apps list in the Games tab collapsible and collapsed by default to avoid accidental taps near the bottom navigation bar.
- Fixed an issue where auto-recording stayed active even after turning off Auto-Record All or a game's individual recording toggle because an ongoing session was not ended when disabled.

## Version 4.4 | December 22, 2026
- Added a Game Analytics screenshot export with a scrollable Report Preview dialog to save the summary card and charts as an Image (PNG) or PDF.
- Fixed CPU, GPU, NPU, and SoC temperature readings dropping to --°C under heavy load (90°C+) by keeping live critical and emergency Thermal HAL readings and tolerating brief shell timeouts.
- Fixed the floating assistive bubble menu showing a stale previously recorded game name when switching to another game without recording enabled (#85).

## Version 4.3 | December 21, 2026
- Added an optional Glass UI toggle (Settings > Theme > Glass UI) with real-time frosted backdrop blur, Android 12+ dialog and assistive menu blur, frosted glass overlay and bubble styling, and automatic switching to the glass app icon.
- Added optional NPU temperature monitoring for the Pill and RTSS overlays, Metric Labels, and Device Diagnostics (#76).
- Redesigned the app icon without the FPS text and updated the splash screen to use the app icon.
- Arranged Display Elements metric toggles into a compact 3x3 grid of selectable toggle chips.
- Fixed status bar and navigation bar icons staying the wrong color when the selected in-app Light or Dark theme differs from the system theme.

## Version 4.2 | December 21, 2026
- Fixed Shizuku BinderProxyMapSizeException crashes during long sessions by properly reusing a single persistent shell process without leaking Binder proxies (#96).
- Fixed the top-left back button showing on the Quick Setup screen during first launch while keeping it visible when opened manually.
- Moved the Check for Updates, Official Website, and Developer cards from the Meter tab into a Check for Updates dialog in the top-right overflow menu.
- Moved the How it works card from the Meter tab into the About dialog and made the Core Capabilities section collapsible.

## Version 4.1 | December 19, 2026
- Added a Quick Setup wizard screen and unrestricted background usage permission request to configure all required and optional permissions in one place.
- Added Metric Labels toggles (global switch plus individual FPS, MS, CPU, GPU, SOC, BAT, RAM, and SWP chips) to hide labels on Pill and RTSS overlays (#92).
- Added a collapsible Chart Settings section to toggle recorded and graphed metrics, plus Power (W) and CPU/GPU Load (%) recording, chart curves, CSV export, and long-press multi-session selection (#72).
- Fixed the Game Analytics graph touch scrubber and sorted combined sessions chronologically from oldest to newest (#72).
- Fixed double-tapping overlay stats stopping after hiding the floating bubble from the bubble menu and reopening from the notification (#70).
- Fixed foreground service timeout crashes (#77, #93, #94), Shizuku BinderProxy leak crashes during long sessions (#95), and browser ActivityNotFoundException crashes (#91).

## Version 4.0 | November 24, 2026
- Added fixes for GPU load showing --% on Qualcomm Adreno devices in Root and Shizuku modes by reading KGSL busy percentage through privileged shell (#69).
- Added direct and privileged sysfs GPU load reading for MediaTek GED devices, falling back to dumpsys gpu only when sysfs is unavailable.
- Added fixes for inaccurate RAM readings showing 100% available and 0 GB used on custom ROMs and virtual memory setups by reading kernel memory info and preventing available memory from exceeding total memory (#69).
- Updated Device Diagnostics to detect and show direct sysfs GPU load readings for both MediaTek GED and Qualcomm KGSL hardware.

## Version 3.9 | November 24, 2026
- Added CPU Load (%) and GPU Load (%) toggles in Display Elements to show live CPU utilization and GPU activity on both the Pill and RTSS overlays (#59).
- Added a Hide Floating Bubble button to the assistive popup menu so you can dismiss the floating assistive bubble and its dialog at the same time (#67).
- Added raw CPU and GPU load readings to Device Diagnostics and included them in exported dumps.

## Version 3.8 | November 22, 2026
- Added a bubble opacity slider under Floating Assistive Bubble in Quick Access settings to adjust the transparency of the floating on-screen bubble, including its inactive OFF state (#65).
- Added dynamic Celsius scale labels with degree symbols to the right vertical axis of the temperature chart in game analytics.

## Version 3.7 | November 21, 2026
- Added a game analytics screen in History with a ten-metric summary card, an interactive framerate and temperature chart, and a frame time chart (#62).
- Added a CSV export button in game analytics to save performance records to local storage or share them with other applications.
- Fixed an issue where Magisk was misidentified as KernelSU due to version string matching.

## Version 3.6 | November 16, 2026
- Swap (Virtual RAM) Overlay: Added a Swap (Virtual RAM) overlay toggle under the RAM Overlays section with usage percentage and GB or MB unit formatting.
- Root Detection Stability Fix: Fixed root mode detection and switch lockout on KernelSU and APatch by inspecting mounts and requesting root execution directly.
- Root and Privileged Diagnostics: Extended Device Diagnostics to show the active operating mode (Root vs Shizuku), detected root manager, su binary location, and version.

## Version 3.5 | November 16, 2026
- Root Mode: Added Root Mode in Settings with automatic root binary detection, allowing rooted devices to run privileged SurfaceFlinger FPS and hardware thermals without Shizuku.
- Dedicated RAM Overlays & Unit Selection: Added a dedicated RAM Overlays section with separate toggles for Available RAM and Used RAM alongside their percentages, and an option to switch between GB and MB units.
- Android 9 Compatibility Fix: Fixed a crash on Android 9 caused by an unsupported text view method.

## Version 3.4 | November 13, 2026
- Battery Current (mA) Toggle: Added a Battery Current (mA) toggle under Battery Wattage in Overlay settings so you can hide the milliamperes value and show only watts.
- Auto-Hide Bubble & Double-Tap Overlay: Added an Auto-Hide Bubble & Double-Tap Overlay option under Floating Assistive Bubble in Settings to hide the green floating bubble while the overlay is visible and let you double-tap the stats overlay to collapse it back into the floating bubble.
- Show Chip Name Toggle: Added a Show Chip Name toggle below Overlay Style when RTSS is selected so you can hide the processor name header at the top of the overlay.

## Version 3.3 | November 11, 2026
- SurfaceFlinger TimeStats Fallback: Added surfaceflinger TimeStats as fallback if Latency wont work.
- Show FPS Option: Added an option in Overlay settings to disable the FPS meter and auto-hide provider settings.
- Tablet Single-Line Fix: Added fixes for single-line overlay wrapping onto a second line on tablets and wide displays (#43).

## Version 3.2 | November 10, 2026
- Battery Power Output: Added an option in Overlay settings to show real-time power consumption in watts and current in milliamperes.
- Battery Diagnostics: Added a snapshot of battery wattage, voltage, and raw current telemetry to Device Diagnostics.
- Start on Boot: Added a setting in the Settings screen to automatically launch the overlay when the device boots up.
- Floating Toolbar: Fixed an issue where the floating toolbar overlapped the on-screen keyboard while typing.
- In-Game Graphics API Switching: Fixed an issue where the FPS counter stopped updating when games switched between OpenGL and Vulkan.
- Auto-Start Cleanup: Turning off Auto-Start on Target Apps now automatically turns off the Accessibility Service when Shizuku permissions are available.

## Version 3.1 | October 31, 2026
- Fixed a crash when opening the floating bubble menu in landscape mode during games.
- Fixed an issue where the Games and History screens could not scroll when the phone was in landscape orientation.

## Version 3.0 | October 16, 2026
- MSI Afterburner Style (RTSS): Added a new hardware overlay layout inspired by MSI Afterburner (RTSS), accessible via the Overlay Style setting.
- Hardware Telemetry Rows: Added multi-row telemetry with distinct color tags for each hardware component, including GPU (Green), CPU with clock frequency in MHz (Sky Blue), dedicated SoC temperature (Cyan), Battery (Amber Gold), available RAM count (Violet), and FPS with frame time and graphics API (Coral).
- Processor and SoC Model Header: Display the detected processor or SoC model anchored at the top of the Afterburner overlay.
- System Font Integration: The overlay text dynamically follows the user's active device font in bold weight.

## Version 2.9 | October 14, 2026
- Accessibility Deadlock Recovery: Added a force stop and reset guided flow to purge dead binders from Android system server when the accessibility service gets stuck in a disabled or crashed loop.
- Dedicated App Info Shortcut: Added an App Info button on the warning banner and malfunction dialog for quick manual force stop access on non-Shizuku setups.
- One-Tap Shizuku Actions: Turn on or restart the accessibility service with one tap using Shizuku.

## Version 2.8 | October 12, 2026
- Single-Line Overlay Mode: Added a toggle in Overlay settings to display all performance, thermal, and RAM metrics on a single horizontal line, optimized for tablets, wide screens, and landscape gaming.
- Telegram Community Link: Added direct Telegram community link (@fpsmeterandroid) in Settings.
- GPU Temperature Fix: Confirmed and finalized the GPU temperature overlay fix for devices with combined Application Processor (AP) sensors (such as the Samsung Galaxy Tab S9 Ultra, #13) using Linux sysfs thermal sensor fallback.
- Third-Line RAM Overlay: Added real-time remaining memory (GB) alongside occupied RAM percentage display on a third overlay line, with an in-app toggle and responsive preview.
- Kernel Thermal Zones Dump: Added an export tool in Device Diagnostics to dump raw Linux sysfs thermal zones and temperatures to a text file (.txt) with direct save, share, and copy options.

## Version 2.7 | October 7, 2026
- In-App Changelog Bottom Sheet: Added a Material 3 bottom sheet that automatically displays release highlights when the app opens after an update, with an expandable section for historical releases and manual access through the top overflow menu.
- Dedicated Device Diagnostics Screen: Added a diagnostics screen showing hardware specifications, thermal readings, battery health, and raw Shizuku command output.
- One-Tap Diagnostic Reporting: Added a button on the diagnostics screen to copy and report system information directly to GitHub issues.
- Overlay Opacity Setting: Updated the overlay opacity slider to adjust only text opacity, keeping the HUD background container consistent.
- Official Shizuku Branding and Privacy Policy: Added the official Shizuku vector icon to the dashboard card and linked the privacy policy in settings.

## Version 2.6 | October 4, 2026
- Scorecard Live Preview Dialog: Added an interactive live preview dialog in History displaying the generated scorecard before opening the system share sheet, complete with a one-tap Share button.
- Floating Overlay Return to App: Added a Return to App button on the floating assistive overlay quick menu, allowing users to return to the main app with one tap while gaming.
- GitHub Brand Icons: Added official GitHub vector icon across the app, replacing placeholder icons in the Check for Updates card, Settings screen, and Developer card.
- Accessibility Service Privacy Configuration: Set android:canRetrieveWindowContent to false in the accessibility service configuration to avoid unnecessary window content retrieval permissions while keeping automatic foreground game detection intact.
- Documentation and CI Status: Added live GitHub Actions Android CI workflow status badge to the README and streamlined feature documentation.

## Version 2.5 | October 4, 2026
- Splash Screen Version Indicator: Added real-time version name and build number display (v2.5) anchored at the bottom of the startup splash screen with system navigation bar insets.
- Shizuku Provider Configuration: Updated ShizukuProvider declaration in AndroidManifest.xml to follow current Shizuku API documentation.

## Version 2.4 | October 3, 2026
- Material 3 Expressive Floating Toolbar: Modernized bottom navigation with a floating toolbar and vibrant action button that sits directly above scrollable content with natural shadow elevation.
- R8 and ProGuard App Optimization: Added minification and resource shrinking, reducing the release APK size from 11.1 MB to approximately 1.6 MB.
- Debug Build Advisory Dialog: Added a warning alert on debug builds explaining the benefits of the optimized release build with direct links to GitHub Releases.
- Full-Screen Content Scrolling: Removed bottom bar constraints so screen content flows smoothly behind the floating toolbar.

## Version 2.3 | October 1, 2026
- Internationalization (i18n) & Simplified Chinese Localization: Added comprehensive Simplified Chinese (values-zh) translation and extracted hardcoded UI strings into resources (PR #12 by @CH-Hu-Bill).
- In-App Language Switcher: Added language selector in Settings (System Default, English, and 简体中文) with instant UI and service context recreation.
- Text Overflow & Layout Fixes: Added single-line ellipsis handling and horizontal scrolling on History session card chips to prevent text clipping across languages.

## Version 2.2 | September 22, 2026
- Independent Overlay Background Opacity: Configure HUD pill opacity (0-100%) independently from text and numbers. Text stays 100% sharp and solid.
- Dual Opacity Controls: Added dedicated "Opacity" and "Bg Opacity" sliders to the Overlay Settings panel.
- Games Screen Shimmer Skeleton Loading: Added animated loading placeholders to the Games screen while apps load in the background.
- Lazy-Loaded Game List: Optimized app startup performance by querying launcher apps only when the Games tab is selected.
- Benchmark Scorecard Template Sharing: Export and share custom benchmark scorecard card images from recorded gameplay sessions via Android Sharesheet.

## Version 2.1 | September 21, 2026
- Dark AMOLED Theme: Pure pitch-black theme (#000000) tailored for OLED and AMOLED displays to maximize contrast, reduce power consumption, and elevate visual immersion.
- Dedicated Settings Screen: Full-page Settings view with theme mode selection (System / Dark / Light), Dark AMOLED toggle switch, Dynamic Colors toggle (Android 12+), developer profile, and project links.
- TopAppBar Overflow Menu: Added top bar options menu featuring About dialog, Settings navigation, and Support & Donation chooser.
- Battery Percentage Overlay Metric: Added real-time remaining battery percentage readout (BAT xx%) to the HUD overlay for fullscreen gaming sessions.
- Unified Battery Telemetry: Automatically merges battery temperature and remaining charge percentage into a compact single indicator BAT <temp> (<level>) when both are active.
- Support & Donation Chooser: Integrated dialog supporting Ko-fi (romelbrosas) and Buy Me a Coffee (rdevzph) platforms.

## Version 2.0 | v2.0 | September 12, 2026
- Auto-Record All Games: Added a universal master toggle on the Games screen to automatically record FPS sessions for any active game or app without per-game configuration.
- Clean Streamlined Game List: Per-game recording dot buttons automatically hide when Auto-Record All is enabled to reduce visual clutter.
- Safety Confirmation Dialog: Added an informative confirmation notice explaining background logging and lightweight memory aggregation before enabling universal recording.
- Assistive Bubble Universal Mode: The floating bubble menu immediately allows 1-tap recording for any active game when Auto-Record All is active without requiring prior list configuration.
- Per-App Icons in History Screen: Session benchmark cards in the History tab display real application launcher icons loaded asynchronously with in-memory LRU caching.

## Version 1.9 | v1.9 | September 9, 2026
- Material 3 Bottom Navigation: Modernized navigation bar separating features into Overlay, Games, and History tabs.
- Per-Game FPS Recording: Lightweight in-memory session tracking aggregating average, peak, and minimum FPS without disk overhead.
- Dedicated FPS History Screen: Inspect recorded gameplay sessions with performance badges, timestamps, and delete confirmation.
- Interactive Floating Assistive Menu: Draggable on-screen bubble expands into a quick HUD menu to start/stop recording and toggle overlay in-game with auto-dismiss.
- Direct Game Launch Button: Dedicated 1-tap launcher button beside every game on the Games screen to launch games directly from FPS Meter.
- Recording Configuration Guard: In-game recording through the assistive menu is strictly gated to games enabled in the Games recording list.

## Version 1.8 | v1.8 | September 7, 2026
- Privacy & Security Hardening: Removed broad QUERY_ALL_PACKAGES permission following least privilege, transitioning cleanly to targeted <queries> launcher-intent filter for game selection.
- Refined Layout Spacing: Streamlined vertical spacing across developer profile and footer action cards for a cohesive interface.
- Official Website: Added quick access to official project documentation, tutorials, and release guides directly from the app.

## Version 1.7 | v1.7 | September 7, 2026
- Qualcomm Snapdragon SoC Temp Fix: Corrected silicon temperature reading on Qualcomm platforms by reading raw cpu-*-usr and gpuss-*-usr thermal zones rather than PMIC battery percentage.
- Dedicated CPU & GPU Temp Toggles: Added separate switches in Display Settings to monitor live CPU and GPU temperatures independently on the overlay.
- Adaptive Multi-Line Layout: Sleek single-line pill for 1 to 3 active overlays, automatically organizing into 2 balanced lines (Performance metrics and Thermals) when 4 or more are active.
- Cross-Platform Hardware Verification: Fully verified across both Qualcomm Snapdragon and MediaTek Dimensity devices.

## Version 1.6 | v1.6 | September 6, 2026
- Real-Time SoC Temperature Monitoring: Query Android Thermal HAL (dumpsys thermalservice) via Shizuku privileged shell access to display live CPU/GPU processor hotspot thermals alongside battery temperature.
- Independent Temperature Toggles: Choose between Battery Temp, SoC Temp, or dual monitoring with compact BATT and SOC overlay tags.
- Built-in Crash Reporter: Process-isolated error activity (:crash) with instant clipboard copying, share sheet integration, and direct GitHub issue filing with pre-filled Markdown reports.
- Landscape Layout Guard: Strict single-line enforcement on the pill overlay prevents wrapping or clipping in wide aspect ratios.
- Stability & Upgrade Protection: Resolved UninitializedPropertyAccessException in FpsOverlayService during app upgrades and cold starts.

## Version 1.5 | v1.5 | September 2, 2026
- Fastlane Metadata Structure: Added structured fastlane metadata and full historical changelogs for automated F-Droid repository indexing.
- Shizuku Integration Clarity: Updated settings documentation to highlight privileged real game FPS monitoring via SurfaceFlinger.
- Build Reproducibility Compliance: Removed external resolver plugin from settings.gradle.kts to comply with F-Droid offline build standards.

## Version 1.4 | v1.4 | September 2, 2026
- SurfaceFlinger Game FPS Provider: Privileged frame monitoring using Shizuku to inspect compositor layers and sample real frame presentation buffers directly from active game SurfaceView buffer queues.
- Automatic Graphics API Detection: Dynamically inspects foreground game rendering pipelines via system GPU telemetry to detect Vulkan or OpenGL ES.
- Graphics API Overlay Badge: Optional on-screen [VK] or [GL] badge displayed on the overlay pill next to the FPS value.
- Self-Healing Layer Recovery: Automated active layer invalidation and presentation timestamp resynchronization to prevent 0 FPS stalls during game switches and splash screens.
- Graceful Fallback Mechanism: Automatically falls back to Choreographer display vsync measurement if Shizuku is stopped or permissions are revoked.

## Version 1.3 | v1.3 | August 23, 2026
- Quick Settings Status Bar Tile: Toggle the overlay on or off instantly from inside any game via Android Quick Settings status bar tile.
- Floating Assistive Quick-Toggle Bubble: Draggable on-screen floating bubble that stays above apps for 1-tap toggle with edge-snapping.
- Auto Game Detection: Configurable Accessibility Service automatically starts monitoring the moment your selected games launch and turns off on exit.
- Target Game and App Selector: Searchable in-app dialog with filter chips (All, User Apps, Selected) to configure auto-start targets.
- Tachometer Brand Icon: Minimalist, high-contrast 2-color app icon in Obsidian Slate and Electric Mint with launcher density centering.

## Version 1.2 | v1.2 | July 15, 2026
- Persistent Storage via SharedPreferences: Saves and restores overlay customization (text color, scale, opacity, metric visibility, and coordinates) across device restarts.
- Reset Settings Option: Added one-tap Reset Settings button with confirmation dialog to restore overlay defaults.
- Interactive Updates Card: Displays installed application version, build flavor, and update verification directly in settings.

## Version 1.1 | v1.1 | July 13, 2026
- Automatic Permission Detection: Automatically detects when SYSTEM_ALERT_WINDOW permission is granted upon returning to the app without requiring an app restart.
- CI Packaging Automation: Implemented GitHub Actions automated release pipeline with release notes extraction.

## Version 1.0 | v1.0 | April 18, 2026
- Initial Release: Lightweight, high-performance real-time FPS monitoring overlay for Android inspired by Samsung Perf Z.
- Choreographer FPS Engine: Display vsync frame timing measurement with low CPU and battery overhead.
- Real-Time Telemetry: Live FPS counter, frame time in milliseconds (MS), and battery temperature in Celsius (TEMP).
- Dynamic Color Thresholds: Real-time color-coded FPS display based on performance drops (green, yellow, orange, red).
- Custom Positioning: Six preset screen positions (top/bottom left/center/right) with freehand drag-and-drop repositioning.
`;
