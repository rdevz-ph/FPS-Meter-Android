# FPS Meter / PerfettoLab — implementation status and qualification boundary

**Status at suspension: VMStat Contract 3.8 (30), 26–27 December 2026.**

This document answers three different questions: what was added to FPS Meter; what has been demonstrated or verified; and what is still needed if a contributor decides to develop, integrate or release it. The source proposal is based on upstream v3.8 and is not itself an official release or an adoption decision. The original contributor has suspended development and has no continuing maintenance/support obligation.

## 1. Summary for an incoming developer

### Substantial implementation exists

The experimental contribution comprises much more than a new overlay metric. Separate but connected components discover hardware and Android capabilities, choose live telemetry sources, operate a native Perfetto recorder with managed lifecycle, retain and verify a trace, run a bounded native Processor worker and publish structured local reports. Selected scheduling, blocking and presentation families were implemented. Evidence contracts, health, partial report semantics, stored identity and export are part of the implementation.

### Verification exists at multiple boundaries

The preserved source-review application assembled and ran its selected JVM tests; native recorder reproduction and a separate private integrated packaging check were performed. Earlier physical candidates demonstrated important short-capture and saved-analysis milestones, including a legacy connection-owned release contract and retained short diagnostics. The latest private VMStat candidate corrected a resource parser/layout issue and passed host and archive-replay tests. None of these establishes general production readiness of the complete diagnostic engine.

### Work remains conditional, not a required development program

The native binary rebuild/load, current upstream reconciliation, final live resource behavior, sustained legacy recording and active interruption, representative modern regression, report/export custody and richer diagnostics remain open. Publication decisions (rights, privacy, notices, CI and approved scope) are separate from engineering qualification. See [roadmap](ROADMAP.md) to select a bounded continuation. Monitoring-only adoption need not complete PerfettoLab.

## 2. Baselines, artifacts and evidence

| Baseline | What it establishes | What it does not establish |
|---|---|---|
| Original upstream v3.8, `5555e3a27d43f23ae37c0cbb3ea13f554067fac7` | Pinned engineering comparison base; original project identity preserved. | Compatibility with newer v4.7. Release-note overlap was reviewed, but no v4.7 tree comparison had been established. |
| Preserved source-only contribution, engineering snapshot before this revision | 331 indexed files replayed, 215 added/modified paths relative to the base, 209 application build/test inputs compared; source-only debug assembly; **155 JVM tests in 31 suites**. Scoped lint 0 errors and no NewApi findings, 221 warnings/3 hints. | Complete integrated native functionality, unrestricted lint, current physical qualification or verification of this documentation revision. The original recorded patch and manifest are tied to the original verified snapshot. |
| Private VMStat Contract checkpoint, v3.8 (30) | **218 JVM tests / 43 suites**, 128 host native sanitizer/lifecycle cases, 27 configuration comparisons, archived VMStat replay and synthetic sustained sequences. | Results on a source-only artifact or a proof of actual live resource route or sustained capture. The checkpoint remains private. |
| Native checks | Recorder bytes reproduced. Descriptor-reader sanitizer test and Trace Processor adapter syntax against pinned headers/archived generated flags. Separate private integrated APK packaged archived native libraries with checksums. Static alignment checked. | Clean full linked Processor from source, runtime load/execution of the integrated APK, redistribution rights, or full current-Android qualification. |
| Build/lint environment | Successful assembly after Kotlin compiler daemon access failed and fallback succeeded. Scoped lint had zero errors/NewApi. | Full unrestricted lint: offline providers `material-icons-extended-desktop:1.7.0` and `graphics-shapes-desktop:1.0.1` were unavailable. |
| Private preservation | Source restoration and functional Android rebuild verified. | Complete APK byte identity or a verified independent secondary physical backup. Private archives and raw evidence remain excluded. |
| This documentation revision | Explains the recorded implementation, evidence and scope for future developers. | No new production modifications, native builds, tests, physical recordings, publication clearance or fresh patch replay. Revalidate documentation-inclusive manifest and links when adopting. |

The original build/replay and checkpoint results are historical handoff evidence, not reproduced in this documentation revision. More exact test details and native build requirements belong in [TESTING.md](TESTING.md), [BUILDING.md](BUILDING.md) and [NATIVE_BUILD.md](NATIVE_BUILD.md).

### Evidence labels

- **Implemented:** code exists in the staged proposal, but may be conditional, internal or incompletely exposed.
- **Host verified:** selected deterministic/unit/native simulation or archived evidence check; no implication of Android runtime execution.
- **Physically demonstrated:** behavior was observed on a named earlier candidate/device and test scope.
- **Experimental / restricted:** requires actual eligibility, profile and lifecycle evidence; not general production availability.
- **Research only / deferred:** relevant method or question exists but broad feature is not implemented/qualified.
- **Unverified:** no adequate evidence in this handoff for that specific claim.

These are not interchangeable. A row may have several labels.

## 3. Original product, monitoring and initialization

| Feature | Implemented/exposed | Current evidence and limits | Useful continuation |
|---|---|---|---|
| FPS and frame time, thermal overlay and controls | Original behavior retained, with selected telemetry integration. [Overlay](app/src/main/java/com/rdevzph/fpsmeter/overlay). | Choreographer and SurfaceFlinger providers have different context and actual privilege requirements. Not every signal is available. | Reconcile newer upstream UI/providers and preserve basic experience on ineligible diagnostics devices. |
| CPU utilization | Interval load sampling and selected UI/session data; [recording](app/src/main/java/com/rdevzph/fpsmeter/recording). | Hardware observations and test interpretation; load counter delta and sampling interval matter. | Validate reset/offline/stale cases and representative overhead. |
| CPU policy/frequency and per-core observations | Policy/hardware discovery, observations and selected report cards in [capability](app/src/main/java/com/rdevzph/fpsmeter/capability) and [CoreReportCard](app/src/main/java/com/rdevzph/fpsmeter/ui/screen/CoreReportCard.kt). | Backend observations and UI summaries have different coverage; no complete end-to-end frequency group timeline established. | Validate units, frequency policy membership, source semantics and useful readouts. |
| GPU activity/load | Capability-driven resolution and typed scope in [GpuMeasurement](app/src/main/java/com/rdevzph/fpsmeter/util/GpuMeasurement.kt), [CapabilityStore](app/src/main/java/com/rdevzph/fpsmeter/capability/CapabilityStore.kt). Partly surfaced in overlay/diagnostics. | Host interpretation/invalidation and physical source observations. Vendor-specific calibration and equivalence unverified; UID work is not necessarily device utilization. | Compare actual drivers and denial/reset/zero cases, reconcile differences in current upstream. |
| Hardware, thermal and battery | Existing and extended hardware/sensor context and source selection. Some interpretations still depend on vendor conventions. | Not a guarantee that a sensor label identifies a specific die or that all runtime units are equivalent. | Typed meaning/sign/units, current source access and appropriate samples; avoid brand-level assumptions. |
| Device initialization | Bounded capability discovery, versioned persistence, stable hardware/source hints, deterministic resolution/fallback. [Capability module](app/src/main/java/com/rdevzph/fpsmeter/capability). | Actual access, permissions, service identity and resource conditions remain dynamic. Not every probe is exposed as a card. | Revalidate meaningful transitions, honest unavailable states, no unnecessary mandatory startup scan. |
| Sessions/history and metrics | Original app's FPS history/control/export plus selected monitoring additions. | Distinct from managed Perfetto capture and diagnostic reports. | Preserve latest upstream fixes; map selected backend metrics to clear user-facing history/export. |

The adaptive design emerged from cross-device research, not a desire to maintain separate manufacturer builds. CPU, GPU, thermal, privilege and frame-source availability can differ even within the same Android release. Stable hints may be reused; authority to access or record must be fresh. [Research index](RESEARCH_INDEX.md) provides the reasons behind these rules.

## 4. Recording architecture: implemented, but qualification is scoped

| Component | Implementation | Status and boundary |
|---|---|---|
| Managed recorder and strategy selection | [ManagedRecorder](app/src/main/java/org/perfettolab/acquisitionresearch/ManagedRecorder.kt) with native ConsumerPort [recorder](app/src/main/cpp/recorder); current capability, profile, resource, peer and ownership checks. | Implemented; exact-session route and restricted legacy B2 trial have earlier short physical evidence. Native library required. |
| Modern exact-session | Session-specific visibility/correlated terminal/release contract. | Earlier Samsung short capture and retained trace. Current shared logic needs sustained modern regression; not proof on every new peer. |
| Legacy connection-owned B2 | Distinguishes owner's session-scoped statistic from independent observer; checks qualified lifecycle and release under restricted conditions. | Earlier short natural/scripted evidence and same-boot retirement/controlled re-entry, including short retained diagnostic capture. Restricted experiment; no broad production authorization. |
| Resource policy | Bounded short-capture and fresh PSI or conservative VMStat-derived quiet resource evidence; guards, normalized recognized layouts and refusal on invalid required observations. | Latest VMStat archive/synthetic correction passed host tests; actual recorder UserService route pending. VMStat is not PSI stall duration; do not equate them. |
| Ownership, journal and recovery | Durable exclusive claim and identity/boot/peer checks, correlated receipt, fail-closed behavior if dispatch/release uncertain. | Broad host/fault simulation and earlier pre-binding death/later-boot runtime evidence. Actual active-recording process death remains unqualified. No automatic retry/switch after uncertain dispatch. |
| Cancellation and retention | Explicit cancel/terminal/release handling, bounded output, verified receipt/digest before replacing retained artifact. | Earlier scripted cancellation within its own scope. Ordinary manual cancel and exact prior-artifact hash preservation on the selected candidate remain qualification items. |
| Trace storage/export | Retained artifact identity and managed export; raw output bounded independently from archive compression. | Implemented; real provider/export receipt and custody checks still required. Storage optimization and longer durations deferred. |

### Why the legacy work matters

Huawei Nova Y63 exposed historical Perfetto v15 behavior without the modern exact-session visibility flag. Rather than weaken safeguards, the research established a potential equivalent *connection-owned* mechanism and demonstrated independent observer contrast for ordered short release. A global session count of zero by itself cannot identify the user's session. Binder exit or successful output cannot prove resource release. The qualified-recovery architecture preserves ownership if anything is ambiguous. The short retained record-and-analyze milestone was significant, but it does not promote arbitrary legacy devices or durations.

The final VMStat Contract corrected recognized layout parsing after earlier resource admission refusal. Archived Huawei/Honor inputs and Samsung control were used; the exact live failure reason of the earlier refused attempt was not retrospectively established. Runtime policy must be examined through the recorder's actual route. Treat this as a current live qualification blocker, not a new manufacturer-specific recorder requirement.

## 5. Local diagnosis and report system

| Feature | Implemented | Evidence and remaining boundaries |
|---|---|---|
| Native Trace Processor integration | Descriptor-based native adapter and supervised isolated worker; bound memory/time/output and input identity. [Foundation](app/src/main/java/org/perfettolab/foundation). | Native libraries absent from source-only distribution; clean full processor linking and real integrated runtime unresolved. |
| Saved-trace analysis | Independent of live recorder eligibility; compatible input, runtime, ARM64 native processing and resource checks. | Earlier Samsung and corrected Huawei exact selected projections. No general Android support claim; runtime API correction needed previously. |
| Fixed SQL / target and windows | [Assets](app/src/main/assets) implement selected extraction, target/trace-local identity, half-open windows and structured rows. | Host numerical reference work; do not replace typed semantics with process names, stale IDs or unconstrained SQL. |
| Scheduler, blocking and presentation families | Selected projections and eligible evidence integrated; health and missing data retained. | Earlier frozen 141 Scheduler-3, 48 Presentation-2, 51 Blocking exact rows per device (240). Selected Phase 05B research 637/637 host rows is a different experiment. No proof of complete scheduler or presentation diagnosis. |
| Diagnostic coverage & partial reports | Family eligibility, trace health, provenance and selected report publication. [ReportGeneration](app/src/main/java/org/perfettolab/foundation/ReportGeneration.kt). | Earlier valid partial report demonstrated. A trace may have no meaningful target data; report success does not establish all families. |
| Local display/reopen & export | [ReportPresentation](app/src/main/java/org/perfettolab/foundation/ReportPresentation.kt), [SavedDiagnosticReport](app/src/main/java/org/perfettolab/foundation/SavedDiagnosticReport.kt), [ManagedTraceExport](app/src/main/java/org/perfettolab/foundation/ManagedTraceExport.kt). | Host identity/selection/cleanup fixtures and observed publication. Current candidate cold reopen, external document-provider behavior and exact selected export verification outstanding. |
| Rich CPU/memory/graphics/correlation/report | Research foundation and selected algorithms, not completed broad product scope. | Phase 05B additional work suspended; Phase 05C–05F and 06 richer analysis/report direction in [roadmap](ROADMAP.md). |

### The Android compatibility correction

Earlier Huawei saved analysis failed on Android 12 with missing `java.math.BigInteger.TWO`; successful desktop JVM tests did not exercise that runtime API boundary. Corrected candidate removed incompatible field/exact conversions, and later saved-trace processing reproduced selected reference rows. This is not evidence about GPU availability or live legacy recorder ownership. The project's compatibility matrix covered many conditional APIs, ABI and platform concerns; some addressed and some require physical or implementation verification. Treat actual API, native process and permission context as necessary, not just SDK compilation success.

## 6. Historical physical observations (scoped and preserved)

| Runtime/case | Reported observation | Explicitly not established |
|---|---|---|
| Samsung Galaxy A15 4G, earlier modern candidates | Short Light and Diagnostic V2 capture, retained output and selected modern lifecycle observations; earlier frozen trace analysis 240 exact projected rows. | Current VMStat build sustained modern capture, all export/cancel/current shared logic, general device compatibility. |
| Huawei Nova Y63, Android 12 / historical Perfetto v15 | Connection-owned B2 natural/scripted release and observer contrast; pre-binding app-process death and later-boot recovery; controlled same-boot retirement and re-entry; earlier short retained trace and five-second Diagnostic V2 analysis with partial report. Corrected saved trace candidate matched frozen 240 exact rows. | Final live VMStat admission, sustained 30/60-second legacy, ordinary manual cancellation, active-recording process death and production authorization; general same-build performance comparison. |
| Honor X6b | Archived hardware/capability, resource layout and historical resolution research. Input archive replay informed VMStat correction. | Live integrated recording/ownership/recovery qualification or same-candidate diagnostic parity. |
| Supplementary Redmi/other device observations | Helped identify GPU/kernel path variability and unknown-source states. | General MediaTek or brand support, calibrated metrics or recorder qualification. |

The tests were not necessarily performed on the same APK or workload. Different measurement sessions do not permit exact temporal correlation. Private identifiers, raw traces and fixture rows are excluded. See [QUALIFICATION.md](docs/perfettolab/QUALIFICATION.md) for scoped procedure and [RESEARCH_INDEX.md](RESEARCH_INDEX.md) for methodology.

## 7. What remains to be done, and by whom

| Goal | Open work | Priority if pursuing that goal |
|---|---|---|
| Local source handoff | Verify this documentation amendment's actual path/link/patch/manifest replay; keep exact old baseline intact. Approval of rights, notices, privacy, CI and release scope. | Essential before external distribution; not approval to publish. |
| Monitoring adoption | Actual v4.7 three-way source comparison; preserve current upstream UI, session/permissions and measurement; qualify distinct contributed metric semantics. | High for a monitoring proposal; does not depend on native diagnostics. |
| Integrated native runtime | Clean pinned linked processor, JNI/native packaged ABI/API/16KiB checks, load, notices and scoped runtime tests. | Essential before asserting functioning advanced diagnostics or distributing natives. |
| Existing recorder qualification | B1 actual route PSI/VMStat read-only then one gated sustained 30s, conditional 60s; manual cancel and active death; modern regression. | Essential for any expanded production recorder claim, not for source study. |
| Report and artifact custody | Cold reopen, exact exported identity, partial report UI and prior-artifact preservation after cancellation/failed attempt. | High if enabling user-facing diagnostics. |
| Cross-platform and analytical quality | Representative runtime, source and process contexts; full relevant Android lint; typed coverage and calibrated user-facing readings; measure overhead. | Select according to feature and target scope. |
| Longer-term research | Remaining 05B, memory, graphics, correlation, integrated qualification and report presentation, longer durations and storage/overhead optimization. | Optional future work; separate research questions, not backlog obligations. |

## 8. Release and ownership boundary

The engineering snapshot is not an official release; there is no ongoing maintenance commitment. Preserve the original upstream MIT notice and applicable third-party notices. Rights for eligible additions and linked native redistribution remain unresolved in the handoff approval process. Source history and CI workflows must be reviewed for unintended releases/uploads, personal identity or private research. The source-only artifact is intentionally distinct from the private integrated checkpoint. A successful local build, past physical pass or improved documentation does not clear publication.

Further reading: [README](README.md), [release context](RELEASE.md), [architecture](ARCHITECTURE.md), [roadmap](ROADMAP.md), [contribution changelog](CHANGELOG-PERFETTOLAB.md), [experimental limitations](docs/perfettolab/EXPERIMENTAL_LIMITATIONS.md), [privacy](docs/perfettolab/PRIVACY.md).
