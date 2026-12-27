# Experimental PerfettoLab handoff — release context

**27 December 2026 | Local source proposal | Not a published release**

This document identifies the experimental contribution checkpoint and explains its relationship to FPS Meter v3.8. It is not a GitHub release announcement, an instruction to install an experimental APK, an official upstream changelog, or an indication that native diagnostics have been production-qualified.

## Why this checkpoint exists

The original contribution expanded the existing FPS Meter overlay into an experimental Android performance investigation platform. It added capability-aware CPU/GPU monitoring and device initialization, a protected Perfetto recording lifecycle, a local bounded Trace Processor and structured diagnostic evidence. Research covered historical Perfetto implementations, Android runtime differences, scheduling and presentation, cross-device capability discovery and resource safety. Implementation and physical qualification were then suspended at VMStat Contract, in order to preserve useful work rather than continue indefinitely.

The contributor has no ongoing maintenance, technical support or development commitment. The original developer/community may choose the scope of any continuation.

## Contribution highlights

- **Live monitoring:** interval CPU load, per-core observations, CPU policy/frequency discovery, GPU source resolution and selected performance reporting integration. Source validity, scopes and unavailable conditions matter; broader calibration and newer-upstream comparison remain necessary.
- **Adaptive initialization:** persistent versioned capability observations plus current permission/route, counter, peer and resource checks. Shared architecture rather than per-model behavior.
- **Native managed recording:** modern exact-session strategy and legacy connection-owned B2 trial driven by actual service evidence. Durable claims, release proof, bounded output and previous-artifact custody protect operations when ownership is uncertain.
- **Resource admission:** short-capture, PSI and conservative recognized VMStat resource policies. Correction for additional allocation-stall fields was validated with archive replay and synthetic sequences; actual recorder route still needs live qualification.
- **On-device diagnostics:** separate saved-trace path, isolated supervised processing, fixed SQL, trace health, typed scheduler/presentation/blocking evidence, selected target/time windows and local structured reports. Missing evidence remains missing rather than zero.
- **Android compatibility:** earlier Huawei saved-analysis failure from a missing Java runtime API was corrected; selected frozen projections later matched earlier Samsung results. These are build-specific observations, not blanket platform support.
- **Research preservation:** methods, source and reviewed synthetic fixtures are intended to allow continuation without private raw traces. A broader diagnostic roadmap includes additional CPU/scheduling, memory, graphics, correlation and report design, not completed features.

See the [dedicated contribution changelog](CHANGELOG-PERFETTOLAB.md), [project status](PROJECT_STATUS.md), [architecture](ARCHITECTURE.md) and [roadmap](ROADMAP.md) for detail.

## Checkpoints and artifacts: do not conflate them

| Item | Established scope |
|---|---|
| Upstream application base | Original FPS Meter v3.8 commit `5555e3a27d43f23ae37c0cbb3ea13f554067fac7`; official release notes are preserved below. |
| Experimental private checkpoint | VMStat Contract 3.8 (30); reported 218 JVM tests / 43 suites, 128 host native sanitizer/lifecycle cases, 27 recording configuration comparisons and archived resource parser/synthetic sequence checks. APK not physically qualified for final live VMStat behavior. |
| Preserved source-only engineering snapshot | Replay of 331 indexed files, 215 added/modified relative to v3.8 and 209 application build/test inputs compared. 155 JVM tests / 31 suites passed. Source-review APK assembled without the two project JNI binaries. Those counts describe the engineering verification before this documentation revision, not a freshly verified amended patch. |
| Separate private native check | Recorder C bytes reproduced, descriptor-reader sanitizers passed, Trace Processor adapter syntax checked against pinned headers and separate private APK packaged archived native libraries. Clean full processor linking and Android execution remain open. No archived binary is granted for distribution here. |
| Physical observations | Earlier modern short capture on Samsung, restricted legacy short release/retention/analysis on Huawei, frozen saved-trace projections on earlier builds, and other capability research. See [qualification](docs/perfettolab/QUALIFICATION.md). These do not qualify the latest source or APK. |

## What this is not

- Not an official FPS Meter update, a signed public APK, or a claim of compatibility with current upstream v4.7.
- Not a complete native distribution. Native reconstruction and linked notices are separate gates.
- Not a completed universal recorder. Sustained 30/60-second legacy recording on final resource policy, ordinary cancellation, actual active recording interruption, modern current-candidate regression and exact report/export custody remain open.
- Not a completed automatic diagnostic or causal bottleneck detector. Report success and retained bytes do not establish full analysis coverage, and the longer-term Phase 05B–06 scope remains unfinished.
- Not publication approval. Rights to additions, third-party notices, source/history privacy, CI triggers and public identity still require decision and review. Private traces, raw fixture rows, signed APKs and local logs are not distributed.

## Developer next steps

Review the contribution independently of the official download. Begin with [README](README.md), [integration guide](UPSTREAM_INTEGRATION.md), [building](BUILDING.md), [native build](NATIVE_BUILD.md) and [testing](TESTING.md). Choose a bounded project objective; a monitoring-only contribution need not complete recorder qualification. Preserve the original upstream release history below as historical context, not as a description of this experimental proposal.

---

## Original upstream FPS Meter v3.8 release notes (historical, preserved verbatim)

The following is the original developer's v3.8 release text supplied with the inherited project. Its download, signature, tutorial and screenshot references apply to the official upstream release page, **not** the experimental source proposal. No official signing key, assets or public release are supplied with this handoff.

# FPS Meter Android v3.8

### What's Changed
- Added a bubble opacity slider under Floating Assistive Bubble in Quick Access settings to adjust the transparency of the floating on-screen bubble, including its inactive OFF state ([#65](https://github.com/rdevz-ph/FPS-Meter-Android/issues/65)).
- Added dynamic Celsius scale labels with degree symbols to the right vertical axis of the temperature chart in game analytics.

### Release Highlights

| Game History Screen | Game Analytics Screen |
| :---: | :---: |
| ![Game History Screen](https://raw.githubusercontent.com/rdevz-ph/FPS-Meter-Android/main/screenshots/3.8/3.8_history_screen.jpg) | ![Game Analytics Screen](https://raw.githubusercontent.com/rdevz-ph/FPS-Meter-Android/main/screenshots/3.8/3.8_analytics_screen.jpg) |

For the complete release history, see [CHANGELOG.md](https://github.com/rdevz-ph/FPS-Meter-Android/blob/main/CHANGELOG.md). For known Android system behaviors and limitations, see [KNOWN_ISSUES_AND_LIMITATIONS.md](https://github.com/rdevz-ph/FPS-Meter-Android/blob/main/KNOWN_ISSUES_AND_LIMITATIONS.md).

### Features
- Choice between Choreographer and SurfaceFlinger FPS measurement providers
- Automatic Graphics API detection (Vulkan and OpenGL ES)
- Two overlay styles: default compact pill and multi-row MSI Afterburner Style (RTSS) telemetry layout
- Samsung-style pill-shaped overlay with cyan labels and white values
- Real-time FPS, frame time (MS), RAM usage, battery power (watts and current), and multi-metric temperature monitoring (CPU, GPU, SoC, and Battery)
- Adaptive layout dynamically scaling across lines, with a single-line mode option for tablets and landscape gaming
- Dynamic FPS color coding (green, yellow, orange, red) based on performance thresholds
- In-memory per-game FPS session recording with dedicated History screen
- Interactive floating assistive bubble with in-game quick control menu and adjustable bubble opacity
- Six preset positions (top/bottom left/center/right) with manual drag support
- Light and dark mode themes
- Multi-language support (English and Simplified Chinese) with in-app language switcher
- Adjustable text size and overlay opacity
- Optional Root Mode and Shizuku integration for one-tap permission grant, SurfaceFlinger game FPS, and hardware thermal monitoring
- Quick Settings status bar tile and automated game detection via Accessibility Service

### Requirements
- Android 8.0+ (API 26)
- Overlay Permission (SYSTEM_ALERT_WINDOW)
- Shizuku or Root (optional, required for SurfaceFlinger real game FPS and SoC temperature monitoring)

### Installation & Setup Guides
Download the APK from the assets below and enable the "Display over other apps" permission when prompted.

> [!NOTE]
> **Which APK should I download?**
> - **Release APK (`FPS-Meter-*-release.apk`) [Recommended]:** Signed with the developer's official release key. Use this build if you want seamless in-place updates from GitHub in the future without needing to reinstall.
> - **Debug APK (`FPS-Meter-*-debug.apk`):** Signed with the default Android/Google SDK debug key generated by automated CI builds. Useful for quick testing, but switching to a release build in the future will require uninstalling first due to Android's signature verification.

If you encounter Play Protect installation blocks or Android 13+ restricted settings warnings when enabling features like Accessibility Service or Shizuku, follow the [Troubleshooting and Setup Guide](./tutorials/README.md).
