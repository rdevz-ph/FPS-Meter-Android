# PerfettoLab research index — methods, results, decisions and continuation

This is a developer-oriented map of the accumulated FPS Meter / PerfettoLab research, not a bibliography of private conversations or a claim that every experiment entered production. The project started with Android hardware monitoring and expanded into system tracing, numerical analysis, capability-driven recording, resource management and evidence-based reports. Much of that work is valuable independently of completing the final application.

The staged contribution contains reviewed source, synthetic verification and documentation. Private device traces, historical raw result rows, signed experimental APKs, personal information, local paths and raw chat material are excluded. Reproduce using owned or authorized fixtures and newly documented candidate identities. Exact historical measurements below are scoped summaries already reflected in the project's reviewed documentation; where detailed evidence is unavailable in the contribution, they are historical references, not independently replayable public fixtures.

## 1. Research philosophy and how to reuse it

The central problem was not collecting the largest trace possible. It was collecting and interpreting *reliable evidence for a specific performance question* despite Android runtime, vendor, driver, protocol and resource variability. The research typically followed a chain:

```text
Question -> documented interface/protocol -> actual device capability
         -> controlled observation -> reference calculation / negative controls
         -> typed bounded implementation -> scoped physical qualification
         -> documented limitations and deferred work
```

The steps establish distinct claims. A Perfetto method advertisement does not prove the method's semantics. A source exposed through ADB does not necessarily work in the recorder's Shizuku UserService. An accepted recording configuration does not prove startup or retained evidence. A valid trace can have no target events. A correct host projection doesn't prove Android runtime compatibility. A report can be accurate but partial. A changed APK does not inherit physical qualification automatically.

For a numerical experiment record: exact input digest, trace bounds and health, processor revision, query hash, target process/thread lifetime, source/track identity, window boundaries, expected schema/units/nullability, ordered or multiset semantics, result/retention counts, peak resource and elapsed time where applicable, warnings and stopping condition. For capture add candidate, permissions, service/peer/boot, profile, requested/actual duration, bytes, receipt, lifecycle and cleanup. Do not needlessly repeat physical recordings if a retained authorized trace answers the question.

## 2. Early hardware monitoring investigations

**Question:** Which live counters can produce meaningful CPU/GPU/frequency measurements across real Android devices?

Initial development extended FPS Meter from FPS/frame time and thermal telemetry toward actual CPU and GPU load. Device observations revealed different CPU frequency policies and vendor GPU interfaces rather than a common Android-wide utilization API. For example, Qualcomm KGSL may provide busy/total interval counters, some GPU paths expose an absolute utilization percentage, and other signals describe per-UID work rather than whole-device usage. A different unit/measurement domain cannot be treated as equivalent merely because the UI says GPU.

**Reusable methods**
- Use successive valid counter readings with a defined interval, units and monotonic/reset handling. Reject denominator zero and stale or inaccessible data rather than report fabricated zero.
- Group CPU frequency by actual policy membership, including offline cores; keep frequency, utilization, placement, affinity and scheduler evidence distinct.
- Discover available candidate paths and semantics at runtime. Persist stable identity and source hints; renew permission, route and counter baselines on use.
- Compare a reading to an independent observation under a controlled workload and measure sampling overhead. A broad qualitative agreement between two monitors does not calibrate either.

**Application:** [capability sources](app/src/main/java/com/rdevzph/fpsmeter/capability), [GPU measurement](app/src/main/java/com/rdevzph/fpsmeter/util/GpuMeasurement.kt), [overlay](app/src/main/java/com/rdevzph/fpsmeter/overlay), [recording/session implementation](app/src/main/java/com/rdevzph/fpsmeter/recording). Core/session exposure remains uneven; latest upstream has independently extended monitoring. Review [UPSTREAM_INTEGRATION.md](UPSTREAM_INTEGRATION.md).

**Remaining:** representative driver/kernel calibration, source scope and invalidation, thermal semantics, actual implementation overhead and UI exposure. Do not assume brand-wide support.

## 3. Presentation and frame pacing

**Question:** Can FPS Meter explain slow display intervals rather than rely on a mean FPS number?

Early trace investigations examined SurfaceFlinger, buffer events, fences, rendering markers, FrameTimeline availability and target surfaces. A mean can hide a few long intervals, and regular acquisition does not establish actual displayed cadence. A process can have multiple surfaces, tracks, lifetimes and work unrelated to visible presentation. Named graphics events differ across runtimes and are not universally available.

**Reusable methods**
- Bind each observation to the selected surface, track, process lifetime and timestamp domain. Distinguish the start/end/instant semantics of event types.
- Identify actual presentation evidence separately from acquisition, queue/dequeue and rendering events. Quantify interval distributions and selected gaps instead of treating all marker intervals as displayed frames.
- Track health/truncation, event counts and retained detail rows separately. A truncated output sentinel is not a physical presentation event.
- Verify matching inputs and independent projection; preserve NULLs, duplicates and absence. If a source is missing, label the family unavailable or partial.

**Application:** [diagnostic foundations](docs/perfettolab/DIAGNOSTIC_FOUNDATIONS.md), [presentation stages SQL](app/src/main/assets/phase04a_presentation_stages.sql), [assets](app/src/main/assets). Earlier saved-trace comparisons independently verified selected presentation projections (48 rows in each scoped device comparison), not universal display-FPS accuracy or every rendering event.

**Remaining:** presentation identity, eligible optional GPU/graphics sources, evidence through display and process changes, attributable frame windows, richer report design. Do not assert graphics causality solely from queue/acquire cadence or high busy.

## 4. Diagnostic foundations — early phases 03, 04 and 05A

**Question:** How can desktop-style SQL analysis become an Android-local bounded, reproducible diagnostic pipeline?

The foundational work built fixed SQL and trace processing contracts, target resolution, explicit half-open windows, typed result rows and report structures. Phases progressively separated trace health, event observations, selected windows, bounded output and actual evidence-family eligibility. Frozen inputs and independent comparison prevented changing the expected answer whenever the implementation changed. Guarded host experiments measured parser/query/output cost and explored limits rather than assuming phones could process the entire trace without consequence.

**Core interval rule:** for a positive-duration interval `[a,b)` intersecting window `[w0,w1)`, count only positive overlap `max(0, min(b,w1)-max(a,w0))`. A boundary-touch contributes zero. Trace-local IDs and lifetimes are necessary; a reused OS PID or TID is not a stable trace identity. Coverage can differ between families, even on the same trace.

**Application:** [core extraction SQL](app/src/main/assets/phase03a_extract.sql), [foundations](docs/perfettolab/DIAGNOSTIC_FOUNDATIONS.md), [worker/report code](app/src/main/java/org/perfettolab/foundation). The implementation includes selected diagnostic projections; the final complete cross-system diagnostic report remains future scope.

**Remaining:** extend only independently validated families, preserve guard/health/precision semantics, check actual minimum Android runtime, and use evidence-linked reports instead of ad hoc interpretation.

## 5. Phase 05B — CPU, scheduling, blocking and competing execution

**Question:** What can be learned about CPU work and waiting in defined target windows?

The work separated actual scheduled running time, runnable/preempted time, sleeping/blocking states and observed competing activity. It investigated per-core and policy behavior, target threads and bounded SQL output. Establishing that a thread was runnable and not executing is different from knowing why it was delayed. A sleeping state does not by itself identify a blocker. A high system CPU load does not identify the target app as the cause.

**Recorded result:** selected Standard host projections matched **637/637** rows in Phase 05B. Independent extended experiments also explored per-core, blocking and competing execution; each had its own result denominator and resource boundaries. The supplied [Phase 05B guide](docs/perfettolab/PHASE05B.md) describes interval, wakeup and attribution rules and a parameterized continuation method. Selected scheduler and blocking results appear in the integrated diagnostic family; full additional Phase 05B work was suspended.

**Reusable continuation**
1. Freeze an eligible trace or create a synthetic interval fixture with named threads, state slices, competing work and explicit boundaries.
2. Compute reference overlaps independently, not using the same SQL expression as the implementation under test without independent controls.
3. Compare each family with correct units, identities, order/multiplicity, NULLs, and coverage. Include touching bounds, clipped intervals, duplicate rows, gaps, stale IDs and unknown states.
4. Distinguish per-thread running time from runnable delay; consider wakeup and blocking only where evidence actually identifies the relationship.
5. Measure parsing, query computation/row delivery, processing, peak worker usage and result size independently.
6. Integrate a verified typed projection rather than an unrestricted diagnostic narrative. A window correlation supports a hypothesis, not automatically causation.

**Remaining:** complete selected additional per-thread/per-core/wakeup/blocking projections, validate actual Android resource cost and integrate richer results as useful. No requirement to restart Phase 05B for a recording-only or monitoring-only contribution.

## 6. Universal Architecture: acquisition research and research-to-production

**Question:** Can a device-independent recorder and analysis pipeline adapt to varying Perfetto implementations without repeating a separate project for every phone?

The AR-00–AR-15 and WP1–WP3 research series addressed discovery, capture configurations, lifecycle, processing and modular transition into the Android application. A core insight was that requested, advertised, accepted, started, retained and attributable evidence are different. For example, an optional source listed in a service inventory may not produce data in the selected workload; a successful recording can still fail a diagnostic family.

- **WP1:** acquisition/configuration and receipt research; separate service discovery and observed producer behavior from successful capture. Reuse configuration semantics and fixtures rather than assuming an advertised method qualifies runtime ownership.
- **WP2:** selective processing research. A scoped host experiment reproduced 693 selected diagnostic results plus three integrity checks (**696**). Query iteration including CLI formatting was measured at 117 ms instead of 3,029 ms (about 25.9x for that specific measured iteration). Calculation/transfer boundaries differed; this does not prove the same end-to-end speedup, reduction in native memory, or device benchmark.
- **WP3:** transition and modular restructuring to preserve verified work rather than replace or expand the entire implementation. A research-to-development path linked acquisition, processing, typed evidence, report and tests; selected physical reconciliation demonstrated specific operations, not general production support.

**Application:** [Compatibility research](docs/perfettolab/COMPATIBILITY_RESEARCH.md), [Architecture](ARCHITECTURE.md), [acquisition contracts](app/src/main/java/org/perfettolab/acquisitionresearch), [foundation](app/src/main/java/org/perfettolab/foundation). [Status](PROJECT_STATUS.md) distinguishes what reached implementation from research alone.

**Remaining:** scoped native reconstruction and actual current-runtime qualification. Preserve analytical evidence eligibility independent of recorder eligibility.

## 7. Historical Perfetto lifecycle and the adaptive recorder

**Question:** What constitutes safe ownership, cancellation and verified release on modern and older ConsumerPort implementations?

On modern services, exact session visibility can identify the recording. Huawei's historical Android 12 / Perfetto v15 path lacked modern exact-session visibility despite recognized methods and a usable connection. The project investigated actual historical source/protocol semantics and alternative evidence, rather than interpreting an omitted field as either success or permanent incapability.

A legacy owning connection may provide session-scoped statistics while active/stopped; another independent consumer may see global lifecycle counts but not that session's owned stats. B2 combines the ordered owner and observer pattern, actual endpoint/peer verification, qualified source/configuration and release. Under a qualified quiet single-session context the transition before/after FreeBuffers can corroborate disappearance. Global count zero alone cannot identify a session, and a nonempty file, ordinary Binder exit or error absence cannot prove release. Exact-session and B2 contracts are related but not interchangeable.

Earlier Huawei natural/scripted release, short retention and analysis, pre-binding process death and later-boot recovery observations were important research-to-runtime milestones. **Pre-binding death did not qualify active-recording death.** Actual ordinary cancellation and sustained final-candidate resource behavior remain open. Maintain the durable claim when uncertain; no automatic retry or fallback after possibly dispatched work.

**Application:** [ManagedRecorder](app/src/main/java/org/perfettolab/acquisitionresearch/ManagedRecorder.kt), [native recorder](app/src/main/cpp/recorder), [Architecture](ARCHITECTURE.md), [Qualification](docs/perfettolab/QUALIFICATION.md).

**Remaining:** current actual-route read-only inspection, scoped sustained captures, ordinary cancellation, active-process interruption, later-boot recovery and modern regression under the changed shared implementation. Consult [roadmap B](ROADMAP.md#5-track-b--finish-qualification-of-the-existing-adaptive-recorder). Do not use historical negative responses or global zero without verified semantics.

## 8. Android platform compatibility research

**Question:** Why can code pass on desktop JVM and fail on a real Android runtime, even with identical trace inputs?

Huawei Android 12 failed earlier saved-trace diagnostics with `No static field TWO of type Ljava/math/BigInteger;`. The application had used a Java field absent on that Android runtime; BigInteger.TWO is introduced on Android API 33, whereas creating the value with valueOf(2L) is compatible with much older APIs. Additional exact-conversion calls were also corrected. This was saved-input processing compatibility, not a GPU telemetry, recording or ownership issue.

Earlier Samsung and corrected Huawei candidates individually matched frozen projections of 141 scheduler, 48 presentation and 51 blocking rows (240 each). They were distinct builds; no same-build performance or comprehensive diagnostic coverage was established. The compatibility work then surveyed 20 relevant systems including Java/Kotlin/runtime, ABI and page size, Perfetto/ftrace/kernel, CPU/GPU, thermal/battery, presentation/FrameTimeline, graphics APIs, memory, background/foreground service, overlays, privilege, storage and interrupted-operation/cache behavior. A 66-item review classified 9 already handled, 10 defects addressed, 19 verify, 19 capability-dependent, 3 future, 2 outside scope and 4 informational. Do not interpret 66 entries as 66 defects or as finished physical testing.

**Reusable methods:** Android API availability must be checked at min supported runtime, not just targetSdk/JDK version. Desugaring and lint can help but do not establish everywhere-supported runtime behavior; scoped lint is not full lint. Include native ABI, actual process, linked/platform dependencies and page alignment. Distinguish platform guarantees from optional OEM/kernel/service behavior. Use [compatibility research](docs/perfettolab/COMPATIBILITY_RESEARCH.md).

**Remaining:** full selected build lint and representative actual runtime checks, dynamic permission/storage/Binder transitions, conditional interface semantics. Core API 26+ and advanced API 29+ eligible ARM64 are separate support boundaries.

## 9. Resource admission, storage and sustained recording

**Question:** Can capture remain safe and useful on devices that expose different memory-pressure evidence?

The recording strategy uses bounded resource/capture contracts. SHORT_V1 is a short-capture contract; PSI_V1 uses fresh pressure-stall observations; VM_QUIET_V1 is a conservative alternative based on recognized allocation stalls, direct reclaim, available memory/reserve and freshness, with optional valid OOM observations. VMStat page/event counts do not reproduce PSI stall-time meaning. Missing or malformed required observations must result in refusal, not guessed zero.

A later legacy candidate refused an admission attempt before dispatch. Archived Huawei and Honor data reproduced a layout rejection involving extra allocation-stall fields. Samsung served as a control. The final VMStat correction recognized aggregate or zoned known layouts and excluded supplemental dimensions rather than summing overlapping counters. Archive replay and synthetic sustained cases passed; actual live UserService route is still unqualified. These results are analytical/resource contract progress, not proof that the earlier physical failure's exact counter was retrospectively known.

Separate storage research found increasing Diagnostic V2 raw capture size with duration; ftrace/ATrace dominated a large observed example. Earlier smaller files had different configurations or incomplete retained duration, so comparing them by requested seconds alone would be misleading. Compressed export can reduce archive size but not the raw recorder's capacity requirement. Analysis RSS and whole-app/device headroom are different resource claims. Storage optimization was deferred; do not start a new workstream just to reduce bytes without preserving evidence.

**Application:** [compatibility research](docs/perfettolab/COMPATIBILITY_RESEARCH.md), [acquisition](app/src/main/java/org/perfettolab/acquisitionresearch), [native](app/src/main/cpp/recorder), [qualification](docs/perfettolab/QUALIFICATION.md). **Remaining:** live actual-context resource sample first, only then a gated sustained duration progression. New duration/size policies require measured evidence.

## 10. Multi-device and resolution studies

**Question:** Do measured capabilities behave similarly under different device/runtime configurations, and can observed resolution changes be associated with performance?

Samsung Galaxy A15, Huawei Nova Y63 and Honor X6b were principal research environments, with supplementary other-device observations. Resolution trials investigated game-mode or system configuration, actual surface/buffer dimensions, frame/timing and hardware evidence. A successfully applied setting did not necessarily prove effective rendering resolution changed. Different gameplay and separate recording/overlay measurement sessions limit controlled causal comparisons. Historical device observations are useful for representative capability categories, not as rankings of device performance or independent proof of a resolution effect.

**Application:** [qualification](docs/perfettolab/QUALIFICATION.md), [compatibility research](docs/perfettolab/COMPATIBILITY_RESEARCH.md). There is no general resolution-scaling feature delivered in the proposal. If this research is revived, define effective surface measurement, workload control/repetition, restore altered configuration, source/clock consistency and independent outcome metrics. A setting or buffer size alone does not establish internal render scale.

## 11. Report, trace custody and evidence interpretation

**Question:** How can a developer trust that the displayed result belongs to the intended attempt and actual trace?

The project identified the danger of preserving a previous successful report while the current attempt failed. Retention itself can be desirable; silently mislabeling the old report as the current result is not. Keep selected input digest, recorder attempt, analysis worker attempt, saved report, export and actual displayed state separate and linked. Native receipt and release need verification before replacing the previous valid trace; guard failure or cancellation must not publish a cancelled replacement. A trace may be sealed and valid yet lack target evidence; a report should represent that as partial/unavailable rather than false zero.

**Application:** [ReportGeneration](app/src/main/java/org/perfettolab/foundation/ReportGeneration.kt), [ReportPresentation](app/src/main/java/org/perfettolab/foundation/ReportPresentation.kt), [SavedDiagnosticReport](app/src/main/java/org/perfettolab/foundation/SavedDiagnosticReport.kt), [ManagedTraceExport](app/src/main/java/org/perfettolab/foundation/ManagedTraceExport.kt). **Remaining:** current-candidate cold reopening, document-provider exports and exact prior-artifact custody checks; additional typed evidence and report UI in the optional Phase 06 track.

## 12. Reading map for future research

| Goal | Start with | A useful output |
|---|---|---|
| Understand foundation/existing implementation | [Architecture](ARCHITECTURE.md), [diagnostic foundations](docs/perfettolab/DIAGNOSTIC_FOUNDATIONS.md) | One coherent data/control flow diagram and eligible input-to-output check. |
| Extend scheduler/blocking | [Phase 05B](docs/perfettolab/PHASE05B.md), [assets](app/src/main/assets) | Independently matched bounded typed projection, uncertainty stated. |
| Extend recording | [compatibility research](docs/perfettolab/COMPATIBILITY_RESEARCH.md), [qualification](docs/perfettolab/QUALIFICATION.md), [roadmap](ROADMAP.md) | Defined capability class and verified lifecycle/resource/retention evidence. |
| Build native diagnostics | [Native build](NATIVE_BUILD.md), [building](BUILDING.md) | Reproducible reviewed artifact and actual runtime loading, not just compile output. |
| Extend memory/graphics/correlation and report | [roadmap D](ROADMAP.md#7-track-d--continue-the-broader-diagnostic-research-vision) | Narrow independently qualified evidence family before joining across families. |
| Compare newer upstream | [integration](UPSTREAM_INTEGRATION.md) | Exact-source reconciliation and a distinct scoped contribution. |

Primary public references for renewed research: [Perfetto documentation and source](https://perfetto.dev/), [Perfetto upstream source](https://android.googlesource.com/platform/external/perfetto/), [Android developer API reference](https://developer.android.com/reference), [AOSP source](https://android.googlesource.com/), [Linux kernel documentation](https://docs.kernel.org/). Pin the actual historical revision relevant to the observed implementation instead of treating current documentation as a guarantee of older behavior.

The complete research vision is described in [ROADMAP.md](ROADMAP.md); current implementation/qualification is in [PROJECT_STATUS.md](PROJECT_STATUS.md). Choose one unresolved question, use existing findings and stop when a decision is justified. The handoff is valuable even if no further research is undertaken.
