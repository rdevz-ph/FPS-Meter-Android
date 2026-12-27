# Integrating the experimental PerfettoLab contribution with upstream FPS Meter

## 1. What is being integrated?

There are two histories:

- **Upstream FPS Meter**, created by Romel Brosas, is the existing Android overlay/session monitoring product. The experimental engineering baseline is official v3.8 commit `5555e3a27d43f23ae37c0cbb3ea13f554067fac7`. It retains the upstream package identity, original attribution and MIT notice.
- **The PerfettoLab contribution** grew from CPU/GPU monitoring into adaptive capability profiles, native managed Perfetto recording, local trace analysis and structured diagnostics. It was developed against the v3.8 baseline and suspended at VMStat Contract. The original contributor is providing a reference without a commitment to port or maintain it.

During handoff, the available official release listing identified v4.7 commit `7cbc6ef014f4bc6faaf1f053495bd95f3b66fe71` (26 December 2026). The project compared its release notes against the preserved base and experimental contribution. **The actual v4.7 source tree was not available for a source-level reconciliation.** Therefore the version references and possible overlaps below are the recorded review baseline, not a verified current merge, definitive implementation comparison, or claim that newer upstream lacks particular capabilities. [Official releases](https://github.com/rdevz-ph/FPS-Meter-Android/releases) · [Official changelog](https://github.com/rdevz-ph/FPS-Meter-Android/blob/main/CHANGELOG.md).

The maintainer may review the entire experimental reference or pick distinct components. The most appropriate outcome may be to adopt only selected ideas, reuse tests, or carry forward none of the implementation. Do not transplant older monitoring/UI code simply because it appears in a larger experimental patch.

## 2. What is most likely to be reusable?

| Scope | Nature of contribution | Integration decision |
|---|---|---|
| CPU/GPU, clock, thermal hardware monitoring | Early motivation of the contribution. Upstream has since added substantial monitoring and UI work. | Compare exact source, semantics and actual evidence. Prefer upstream controls and working features; port only distinct useful adapters, capability rules or tests. |
| Device initialization and capability resolver | Persistent stable observations, live dynamic checks, deterministic source selection and unavailable semantics. | Identify overlap with upstream diagnostics. Preserve generic capability contracts and avoid duplicate scans or inconsistent state. |
| Managed Perfetto capture | Native ConsumerPort integration, Shizuku/Binder route, exact-session and restricted B2 lifecycle, claims, resource admission, release/retention/recovery. | Review as a coupled unit; sharing permission or telemetry-shell setup alone is not equivalent to capture ownership. |
| On-device Trace Processor and diagnostics | Isolated bounded worker, pinned native adapter, fixed SQL, eligible target/time windows, typed evidence and health. | Can be considered independently of live recorder qualification for saved inputs. Native reconstruction required; preserve report integrity. |
| Local reports and custody | Input/attempt/report/export identity, partial/unavailable families, previous valid artifact retention. | Integrate coherently with upstream screen/navigation/share conventions, without losing the distinctions between performance session history, trace and diagnostic report. |
| Research and future diagnosis | Historical methods, selected numerical evidence, platform compatibility, adaptive recording and optional Phase 05B–06 roadmap. | Valuable as reference independently of code adoption. Not a requirement to carry forward every planned feature. |

## 3. Recorded v3.9–v4.7 release-note intersections

These are review targets, not verified source conflicts. Each row names what should be preserved from newer upstream and what experimental contract may provide an independent addition.

| Release-note milestone | Integration question, source navigation and necessary evidence |
|---|---|
| v3.9 — live CPU/GPU and diagnostics | Compare upstream source controls and [capability adapters](app/src/main/java/com/rdevzph/fpsmeter/capability), [GPU measurement](app/src/main/java/com/rdevzph/fpsmeter/util/GpuMeasurement.kt). Are metrics device-wide or per-UID, absolute or interval ratios? Check units, source priority, unavailable handling. Preserve current upstream presentation; add only demonstrated independent semantics. |
| v4.0 — KGSL/GED and RAM accounting | Review busy/total counters, absolute GED percentages, clock/reset/denominator and privileged route behavior. Preserve upstream RAM accounting; distinguish system resource admission from target memory. Compare negative cases rather than vendor names. |
| v4.1 — time series, charts, CSV, setup/service fixes | Preserve upstream settings, notification timing and session schema. Review [session recording](app/src/main/java/com/rdevzph/fpsmeter/recording) and [screens](app/src/main/java/com/rdevzph/fpsmeter/ui/screen). FPS history samples are not native Perfetto traces or reports; decide migration and export identity separately. |
| v4.2 — Shizuku proxy lifecycle | Keep newer long-lived telemetry shell fixes. Compare [ShizukuHelper](app/src/main/java/com/rdevzph/fpsmeter/shizuku/ShizukuHelper.kt), [ManagedRecorder](app/src/main/java/org/perfettolab/acquisitionresearch/ManagedRecorder.kt). Shared shell/permission flow must preserve exclusive claim, peer/epoch, Binder exit and actual release semantics. |
| v4.3 — UI, NPU and branding | Preserve upstream navigation, appearance, NPU handling and app artwork. Offer diagnostic entry points in a coherent place where eligibility and unavailable state can be explained. Do not claim an NPU or newer UI feature for the old proposal. |
| v4.4 — image/PDF, thermal and attribution | Keep upstream performance exports and thermal continuity. Reconcile upstream foreground model with immutable [ForegroundTarget](app/src/main/java/com/rdevzph/fpsmeter/overlay/ForegroundTarget.kt). A session image/PDF is not a trace/report export. Ensure artifact identity, user consent and no unrelated information in export. |
| v4.5 — leaderboard and automatic session lifecycle | Preserve existing session start/stop/toggle fixes. A foreground session switch must not silently move a live Perfetto target or clear an unresolved recording. Validate independent state guards and transitions. |
| v4.6 — KGSL fallback and PDF fix | Preserve upstream fixes; compare source fallback, units, denominator zero/reset, permission denial and actual source scope before introducing another resolver. |
| v4.7 — CPU clocks, app logs and updates | Preserve upstream clock display and update behavior. Compare per-core/policy observations, units and stale readings. Review flavor manifests, log content, network behavior and update/release channels independently from system trace data; see [privacy](docs/perfettolab/PRIVACY.md). |

## 4. Recommended source-level review (before any merge decision)

1. **Identify inputs.** Obtain the exact chosen official source snapshot and confirm release revision. Keep separate read-only reference trees for v3.8, the experimental proposal and chosen newer upstream. Record archive digests and revisions. A local source ZIP comparison does not require configuring a remote or triggering CI. Preserve the original verified engineering snapshot; documentation amendments require their own reviewed patch and manifest.
2. **Inventory common changes.** Compare the v3.8-to-proposal delta and v3.8-to-newer-upstream delta. Review build scripts and catalogs, manifests and flavors, native packaging, CI, UI navigation/settings, services, permissions, capabilities, session storage/schema, data exports and tests. Classify each intersection: upstream already supplies equivalent semantics; complementary addition; true conflict; independent diagnostic component; experimental/deferred; excluded.
3. **Compare semantics, not names.** For a common live GPU metric, establish domain, units, source and sample validity; for frequency determine policy/cores; for thermal establish sensor meaning. For common permissions determine which caller, execution route, revocation and failure state. A superior or equivalent upstream implementation should be retained. Port independent negative tests when valuable.
4. **Select scope.** A monitoring-only patch can omit all native capture/analysis integration. If integrating diagnostics, retain coupled contracts rather than cherry-pick an appealing Record button or disable a safety check. Decide whether saved trace analysis can be offered separately while live capture is unqualified. Document the rejected/deferred components.
5. **Reconcile user-facing behavior.** Use upstream session history and navigation intentionally; keep live performance history, recorded system trace and diagnostic report distinct. Respect target identity and lifecycle, privacy, permission transitions, previous valid artifacts, and explicit partial/unavailable states. Verify storage/provider/backup and update behavior.
6. **Reconstruct native boundary.** Follow [BUILDING](BUILDING.md) and [NATIVE_BUILD](NATIVE_BUILD.md), inspect JNI exports, AIDL, process/ABI/API/manifest, linkage, native library inclusion and alignment. Source-only assembly omits the two project JNI runtime binaries; never substitute a private archived library as a distributable default. Resolve linked notices. Run actual runtime loading/address contract checks on an approved integrated candidate.
7. **Verify selected change.** Use [TESTING](TESTING.md) and [qualification](docs/perfettolab/QUALIFICATION.md). Reproduce distinct monitoring/diagnostic contracts with host/fixture cases; use appropriate current physical runtime evidence for permission, Binder, native, recording/recovery and export behaviors. Do not inherit previous APK qualification or claim complete integration from a compile.
8. **Separate engineering from publication.** Confirm approval for contributions/rights, original and linked notices, history/privacy, CI workflow triggers and release/signing identities. No publication, PR, maintainer contact, remote operation or maintenance commitment follows automatically from this document.

## 5. Contracts not to break when combining code

### Monitoring and capability initialization
The live measurement and discovery modules may overlap upstream. Stable observations should be stored as bounded/versioned hints; dynamic access and counters must be renewed when used. Keep unit, scope, reset and unavailable semantics. Avoid two concurrent exhaustive diagnostics at startup. Preserve upstream improvements.

### Acquisition and lifecycle
The recording stack spans managed operation, native protocol, Shizuku/Binder identity, resources, exclusive durable claim, output bounds, qualifying terminal/release and retention. Exact-session and B2 strategies are not arbitrary feature flags. A service method listing does not prove lifecycle. Do not switch strategy/retry after ambiguous dispatch, accept global zero as unique ownership, drop resource admission, or clear journal based on an empty callback. Integrate coherently with [native recorder](app/src/main/cpp/recorder) and [acquisition](app/src/main/java/org/perfettolab/acquisitionresearch). Preserve recovery refusal when ownership is uncertain.

### Analysis and reports
Saved-trace processing must remain independent of recording permission/eligibility. Preserve worker isolation and resource limits, pinned Processor/SQL, immutable input/target identity, typed windows and evidence, eligibility, report publication and export provenance. A family can be unavailable while other evidence is valid. A stale previous report must not appear to be the current attempt. Useful entry points: [foundation](app/src/main/java/org/perfettolab/foundation), [assets](app/src/main/assets), [saved reports](app/src/main/java/org/perfettolab/foundation/SavedDiagnosticReport.kt), [trace export](app/src/main/java/org/perfettolab/foundation/ManagedTraceExport.kt).

### Native and Android compatibility
Core FPS Meter targets Android 8/API 26+; advanced diagnostics require an eligible API 29+ ARM64 runtime and actual linked components. Do not assume current Gradle/JVM compilation, a successful source-only APK or historical test means the runtime can load or use the native libraries. Review new targets/manifests, Android Java API availability, page alignment, foreground/service, permission, storage/document-provider, process-death and recovery. Full native distribution and public release are separate decisions.

## 6. Practical review outcomes

A review might conclude, for example, that upstream already supplies a better live GPU implementation but a particular source-semantics test is useful; that saved-trace analysis is worth prototyping before managed capture; or that the integrated source should remain an experimental reference because native reconstruction or lifecycle qualification is not complete. All are valid outcomes. The substantial contribution does not impose the broader research program on the original developer.

For the purpose and status of each component, see [Project status](PROJECT_STATUS.md) and [Architecture](ARCHITECTURE.md). To select a next development objective, see [Roadmap](ROADMAP.md), and for the historical reasoning and methods, [Research index](RESEARCH_INDEX.md).
