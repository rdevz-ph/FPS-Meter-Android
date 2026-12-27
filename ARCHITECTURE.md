# Architecture

FPS Meter provides live performance monitoring. PerfettoLab adds a capability-aware investigation pipeline that discovers available sources, acquires an eligible Android system trace, proves ownership and release, retains verified bytes and runs bounded analysis locally. One shared recorder and diagnostic engine serves devices that meet the same capability contract. Unsupported routes leave eligible monitoring and saved-trace operations available.

Approach B, Targeted Modular Restructuring, keeps the existing FPS Meter application, overlay and session model. Alternative C introduces modular discovery and deterministic resolution at capability boundaries. The same architecture serves modern and restricted legacy Perfetto environments. Manufacturer observations inform qualification and test coverage. Actual admission depends on runtime access, protocol evidence and resources.

~~~mermaid
flowchart TD
    System[Android APIs, sysfs and Perfetto service] --> Cap[Capability observation and resolution]
    Cap --> Live[Live FPS and telemetry overlay]
    Live --> Session[FPS sessions, reports and CSV]
    Cap --> Strategy[Capture profile and strategy admission]
    Strategy --> Service[Shizuku UserService and ARM64 recorder]
    Service --> Release[Ownership, release and journal verification]
    Release --> Snapshot[Bounded trace retention and receipt]
    Import[User-selected saved trace] --> Worker
    Snapshot --> Worker[Supervisor and isolated JNI Trace Processor worker]
    Worker --> Extract[SQL and independent evidence families]
    Extract --> Report[Diagnostic report and provenance checks]
    Report --> Export[Local persistence and explicit export]
    Snapshot --> Export
~~~

Paths in the following tables are relative to the repository. The package names under `app/src/main/java` also describe the runtime boundaries.

## Live monitoring and device initialization

| Component | Contract |
|---|---|
| [Overlay and foreground selection](app/src/main/java/com/rdevzph/fpsmeter/overlay) | Chooses Choreographer or compositor evidence, samples telemetry and follows current foreground state. An overlay FPS estimate and an attributable trace presentation event have different evidence contracts. |
| [FPS session recording](app/src/main/java/com/rdevzph/fpsmeter/recording) | Stores sampled history and accumulates CPU groups for a session. Per-core busy time derives from valid counter deltas. Frequency policies group related CPUs, while online state and missing observations constrain interpretation. |
| [Capability store, profile and resolver](app/src/main/java/com/rdevzph/fpsmeter/capability) | Stable SoC, CPU maxima and source hints can persist under the install, OS fingerprint, ABI and adapter identity. Persisted hints never grant shell privileges. Change of execution context, Shizuku generation, freshness, probe failures or app/system update must cause revalidation as appropriate. |
| [Hardware metric adapters](app/src/main/java/com/rdevzph/fpsmeter/util) | Resolve readable and understood interfaces. A percentage, interval busy-time ratio and app-scoped work counter have different units and scope. Reset, missing or ambiguous values remain unavailable. |

Comprehensive device initialization remains an expansion task. Current startup and persisted profile support are implemented. Event-driven refresh for every possible device, permission and source transition has not been fully qualified.

## Acquisition, release and recovery

`DiagnosticsActivity` starts [ManagedCaptureService](app/src/main/java/org/perfettolab/foundation/ManagedCaptureService.kt), which owns the foreground capture operation. [ManagedRecorder](app/src/main/java/org/perfettolab/acquisitionresearch/ManagedRecorder.kt) freezes its target, duration, profile and strategy under one exclusive durable claim. [PerfettoDiscovery](app/src/main/java/com/rdevzph/fpsmeter/capability/PerfettoDiscovery.kt) and the recorder inspect the actual service, granted route, sources and reply contract. [CaptureProfile](app/src/main/java/org/perfettolab/acquisitionresearch/CaptureProfile.java) and [SchedulingCaptureConfig](app/src/main/java/com/rdevzph/fpsmeter/capability/SchedulingCaptureConfig.kt) encode the bounded request. Optional graphics, timeline and memory inputs depend on eligibility. Selected sources must provide the applicable startup observations. Coverage is checked separately after ingestion.

| Path | Eligibility and release evidence |
|---|---|
| Modern exact-session | Requires explicit visibility and verifiable session identity. Scope startup, cancellation, absence and release checks to the owned session. Use the live peer observation and negotiated methods, regardless of device brand. |
| Legacy connection-owned B2 | Restricted debug configuration C trial. Own the verified ConsumerPort connection and compare its positive active/stopped statistics with a separate read-only observer. Require typed terminal and scoped release acknowledgements, peer continuity and ordered pre/post observations. The observer's global counters corroborate the transition. The idle negative reply and zero counter each have limited scope. |
| Unsupported or unresolved | Refuse admission. Session ambiguity blocks native dispatch or subsequent recording until the applicable recovery contract is met. There is no fallback after ambiguous dispatch. |

[LifecycleQualification](app/src/main/java/org/perfettolab/acquisitionresearch/LifecycleQualification.kt) distinguishes natural end from proven cancellation. In the reviewed legacy quiet-session envelope, the positive owner statistics disappear only after scoped release and the fresh observer corroborates the global transition. Same-boot retirement additionally requires matching receipt, claim, boot and cleanup checks, including Binder exit. Competing activity, truncated responses, an unsupported method or a lost acknowledgement cannot authorize retirement. The established envelope does not demonstrate all producer memory reclamation.

[RecorderJournal](app/src/main/java/org/perfettolab/acquisitionresearch/RecorderJournal.kt) persists exclusivity before remote dispatch. A positively never-invoked attempt can retire after verified local cleanup. Process loss, stale epoch, lost terminal/release evidence or ambiguous startup keep the journal fenced. A verified later boot is the recovery path for unresolved ownership. UI history is evidence for inspection and has no authority over the journal.

[IRecorder](app/src/main/aidl/org/perfettolab/acquisitionresearch/IRecorder.aidl) is the Binder boundary. [RecorderService](app/src/main/java/org/perfettolab/acquisitionresearch/RecorderService.java) performs privileged capture under the qualified Shizuku execution context. [ConsumerPortRecording](app/src/main/java/org/perfettolab/acquisitionresearch/ConsumerPortRecording.java) passes configuration, capture bounds and resource signals across JNI to [the native recorder](app/src/main/cpp/recorder). Its bounded protocol parser checks correlated replies and peer identity. The resulting descriptor and receipt still require validation at the managed boundary.

## Resource protection

| Strategy | Entry condition and runtime guard |
|---|---|
| `SHORT_V1` | Five-second envelope. Uses bounded sink, admitted memory and continuous protection appropriate to that duration. |
| `PSI_V1` | Sustained capture with readable fresh memory PSI. Applies headroom, pressure and observation-continuity checks. |
| `VM_QUIET_V1` | Confirmed PSI read-access failure, understood VMStat families and MemAvailable, then a bounded quiet window. The same strategy remains in force throughout the attempt. Changing counter schema, reset, stale sample, low headroom or reclaim activity leads to refusal or stop. |

See [RecordingResources](app/src/main/java/org/perfettolab/acquisitionresearch/RecordingResources.java) and [GameplayPressure](app/src/main/java/org/perfettolab/acquisitionresearch/GameplayPressure.java). VMStat observes events and scanned pages rather than PSI full stall time. Aggregate and zoned forms must be selected without overlap. Known supplemental stall dimensions are excluded from arithmetic, unknown siblings still withhold, and decreasing counters invalidate the observation. A saved inspection cannot authorize a later recording. The 60-second envelope requires matching successful earlier qualification and remaining output/storage margin. A failure after dispatch still needs the same release proof.

## Ingestion, extraction and reports

The [supervisor](app/src/main/java/org/perfettolab/foundation/ProcessingSupervisor.kt) starts a separate [worker](app/src/main/java/org/perfettolab/foundation/ProcessingWorker.kt). Its ownership and recovery fence is independent of capture admission. A bounded snapshot fixes the byte count and digest before [the descriptor reader](native/trace-processor/perfettolab_jni/descriptor_reader.h) sends bytes to pinned Trace Processor. A saved trace can be analyzed without a usable live recorder on that device.

[ProcessingSafety](app/src/main/java/org/perfettolab/foundation/ProcessingSafety.kt) defines the processing modes. A uses 900 MiB preflight and a 512 MiB available-memory floor. Debug B uses 750/448 and C/D use 600/384. The standard worker RSS ceiling is 768 MiB, with 1,024 MiB for the applicable qualification lane. Deadlines are constrained, and the 120,000,000-byte input exception applies to the expanded extraction path. The capture resource checks are separate. Preserve stage identity, monitored headroom and actual worker cleanup before accepting a result.

[SQL assets](app/src/main/assets) cover core extraction, presentation windows and stages, rendering markers, and retained scheduling and blocking. [Evidence contracts](app/src/main/java/org/perfettolab/foundation/contracts) evaluate families independently. [Diagnostic interpretation](app/src/main/java/perfettolab) clips trace intervals, keeps exact units, and distinguishes unknown input, unavailable source, allocation failure, incomplete coverage and validated evidence. A retained runnable interval is evidence about observed scheduler state. It does not establish a wakeup-to-run pair by itself.

[EvidencePublication](app/src/main/java/org/perfettolab/foundation/EvidencePublication.kt) and [PublicationIndex](app/src/main/java/org/perfettolab/foundation/PublicationIndex.kt) validate and select the saved evidence and report. The report keeps worker attempt, source snapshot digest, and capture receipt where applicable. Failures preserve the prior valid selection. [ManagedTraceExport](app/src/main/java/org/perfettolab/foundation/ManagedTraceExport.kt) stages and verifies explicit exports, with cancellation and limited provider-dependent cleanup. A valid partial report can coexist with incomplete capture coverage. Review [qualification](docs/perfettolab/QUALIFICATION.md) and [application privacy](docs/perfettolab/PRIVACY.md) before exercising these paths.

## Integration invariants

1. **Keep capabilities and measurements scoped.** CPU clock, utilization, runnable state, placement, affinity and actual execution describe different quantities. A GPU counter scoped to one UID cannot be reported as whole-device load without supporting semantics. Record units, route and observation interval. A stale, malformed or unavailable counter must remain unavailable.
2. **Bind the acquisition before dispatch.** Preserve the attempt, frozen configuration, peer, boot and exclusive claim across RPCs. Release requires the appropriate terminal response and visibility checks for the selected route. B2 requires a quiet session environment and corroboration from its independent observer. Global zero and a Binder exit each provide only one part of that proof. A positively never-invoked attempt and an interrupted attempt after dispatch have different retirement conditions.
3. **Separate custody from processing.** A bounded sink's capacity, its sealed byte length, verified release and the digest in the matching receipt all have distinct roles. Bytes alone do not establish publishable capture. A failed analysis should leave the verified trace available. A cancelled or unresolved capture should preserve the previous valid trace. The trace digest, capture attempt, analysis attempt, saved report and exported copy are separate identities.
4. **Separate analytical scope from collection.** Track requested and configured sources, producer activation, parsed retained events, target attribution and coverage separately. Clip positive-duration intervals to half-open windows `[start, end)` using trace-local identities. Compare typed rows with nullability and multiplicity preserved. A truncated section or trace-health warning can limit the claim even when the worker successfully publishes a report.
5. **Keep native verification tied to the build.** SDK/ABI eligibility, ELF structure, packaging and Android execution are separate checks. The proposal includes the recorder source and processor adapter but the source-only APK omits both JNI libraries. [Native build](NATIVE_BUILD.md) and [Testing](TESTING.md) describe the reconstruction and qualification gates. [Experimental limitations](docs/perfettolab/EXPERIMENTAL_LIMITATIONS.md) records where the contract remains unqualified.
