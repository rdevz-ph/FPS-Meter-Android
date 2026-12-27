# PerfettoLab: development history, product vision and continuation roadmap

**Handoff baseline: VMStat Contract, FPS Meter 3.8 (30) — 27 December 2026.** This is the roadmap of an independent experimental contribution to [FPS Meter](https://github.com/rdevz-ph/FPS-Meter-Android), not the upstream maintainer's official roadmap. The original contributor has suspended active development and offers no commitment to further implementation, support or maintenance. Contributors may adopt one feature, the integrated architecture, or none of it. This document records the intended direction so that knowledge is not lost even if the application never progresses beyond this checkpoint.

## 1. What the project is trying to become

FPS Meter began as a useful real-time Android performance overlay: FPS, frame time, thermal and other measurements, together with gameplay session history. The contribution originally aimed to add CPU and GPU utilization. Investigation quickly exposed a deeper problem: an FPS counter can tell a player that performance deteriorated, but it cannot explain *what happened in the Android system during that interval*.

For example, a game may display a relatively steady average FPS and still experience several long frames. A high GPU counter might indicate heavy rendering work, but the meaning of that counter depends on the GPU interface. A CPU thread might spend 40 ms runnable without being scheduled, sleeping on a synchronization primitive, or executing; those are quite different observations. A surface buffer may be acquired regularly without being presented at the same cadence. An individual utilization average cannot distinguish these cases. Nor does any one of these observations prove a bottleneck.

The longer-term PerfettoLab vision was therefore an on-device performance investigation workflow:

1. Observe gameplay and identify symptoms with the existing FPS Meter overlay.
2. Discover the actual capabilities of the Android device rather than assume all devices exposing Android or Perfetto behave alike.
3. Collect a bounded system trace containing the relevant supported evidence, using an ownership- and recovery-safe recording lifecycle.
4. Analyze the trace locally, without requiring the user to run desktop SQL tools or send an unreviewed trace to a service.
5. Identify the target app and time windows, measure presentation intervals and scheduler behavior, and produce typed, attributable observations.
6. Correlate further CPU, memory, graphics and resource evidence as those families become qualified. Explain what was observed, how strongly it supports a hypothesis, and what remains unknown.
7. Present a useful, navigable report and enable explicit local exports while preserving the raw-artifact and report identity.

The goal was a powerful but accessible diagnostic tool: **a user should be able to press Record, then Analyze, and get the strongest honest result their device and trace allow.** That simplicity belongs at the user interface; the implementation may legitimately be complex where security, protocol variation, accuracy, resource limits or interrupted-operation recovery require it.

### The intended architecture

```text
                   FPS Meter (overlay / sessions / settings)
                                      |
                 Device initialization + capability profile
                 Stable observations | current route checks
                         /                         \
       Adaptive live monitoring          Adaptive diagnostic acquisition
    CPU / GPU / clocks / thermal          modern exact-session | legacy B2
      or explicit unavailable              supported profile and resource guard
                         \                         /
                          Local trace / saved trace import
                                      |
                       Isolated bounded Trace Processor
                                      |
              Trace integrity + metadata + target/time windows
                                      |
        Presentation | scheduling | blocking | future evidence families
                                      |
               Evidence eligibility, correlation and interpretation
                                      |
                     Local report / history / explicit export
```

The architecture is shared, not one recorder per manufacturer. Samsung and Huawei were early modern and legacy capability environments; Honor and other devices help test different kernels, drivers and runtime routes. It is not a guarantee of universal compatibility. A device may support only the original FPS overlay, enhanced telemetry, saved-trace analysis, or a particular managed capture profile. A missing or unqualified capability should disable only the dependent feature when possible. The persistent profile reuses stable findings; permissions, service identity, live counters and resource conditions are checked when they actually matter. See [architecture](ARCHITECTURE.md) and [status](PROJECT_STATUS.md).

## 2. How the project reached the current state

This is a retrospective map, not a list of unfinished requirements.

| Development period or work package | Why it existed | Result at suspension |
|---|---|---|
| Initial FPS Meter contribution | Extend live FPS/thermal monitoring with CPU load, CPU frequency policy awareness and GPU utilization. Hardware experiments showed different counter paths and meanings. | Selected telemetry adapters, interval interpretation, per-core observations and integration with UI/session infrastructure. Further calibration and newer-upstream reconciliation remain open. |
| Early PerfettoLab foundations (03–04 series) | Replace manual desktop trace inspection with repeatable extraction of frame/presentation and system evidence. | Fixed SQL, target identity, trace-local windows, bounded sets of rows, health/truncation checks, typed results and report machinery. Not every graphics signal equates to displayed FPS. |
| Phase 05A and 05B | Extend the diagnostic report beyond frame statistics into execution, runnable and blocking behavior; compare independent calculations against frozen inputs. | Selected projections integrated; 05B selected Standard host comparison 637/637. More extensive CPU/scheduling experiments exist as research. Full Phase 05B and later evidence families were not completed. |
| Three-device and resolution studies | Test whether measurements and trace semantics travel across different Android/device environments; investigate effective resolution rather than assume a setting changed rendering. | Useful findings about telemetry, presentation, workload and evidence limitations. No shipped universal resolution-scaling feature and no controlled proof of device-wide causal performance ranking. |
| Universal Architecture WP1/WP2/WP3 | Separate discovery, recording and processing; preserve the successful research while making the Android implementation practical. | Recording/configuration qualification methods, selective derived results, modular integration. WP2 reproduced 696 selected results/checks; measured query iteration improvement was not a whole-operation speed or memory claim. |
| Main Development V2 | Move from research demonstrations to a usable integrated app with durable capability profiles and bounded recording/processing. | Modern exact-session recording, legacy connection-owned recording trials, native Trace Processor, local reports, storage and resource safeguards. Some initial broad architecture tasks were deliberately narrowed to achieve usable delivery. |
| Runtime and legacy compatibility | Resolve Huawei saved-analysis failure and older Perfetto service behavior without weakening ownership. | Android runtime API corrections, 240/240 frozen projection rows on earlier Samsung and Huawei builds, legacy B2 observer-based release proof, bounded short retained capture and pre-binding recovery observations. Distinct build-specific evidence, not full legacy authorization. |
| Adaptive / Resource / VMStat contracts | Replace simplistic memory admission with bounded, actual-route resource observations; preserve identity and cancellation/recovery as requirements. | Conservative VMStat layout correction and host regression evidence. Live sustained resource admission, 30/60-second legacy qualification, manual cancel and active-process termination remain open. |
| Final preservation | Suspend implementation rather than imply production readiness. Preserve useful code, research, tests and an independently replayable proposal. | Source-only engineering snapshot assembled, 155 JVM tests/31 suites. Private native integration check separate; clean native reconstruction, rights and publication gates open. |

The detailed evidence and methods are in [RESEARCH_INDEX.md](RESEARCH_INDEX.md), [CHANGELOG-PERFETTOLAB.md](CHANGELOG-PERFETTOLAB.md), [QUALIFICATION.md](docs/perfettolab/QUALIFICATION.md) and [PROJECT_STATUS.md](PROJECT_STATUS.md).

## 3. Choose a continuation, not an obligation to finish everything

| If your goal is… | Start here | You do **not** need to… |
|---|---|---|
| Improve upstream monitoring | Track A then C. Compare newer upstream adapters and session/readout semantics. | Integrate the recorder or finish advanced diagnostics. |
| Review the experimental contribution as an engineering reference | Track A, inspect source and fixtures. | Publish an APK or promote a debug trial to production. |
| Enable qualified on-device recording and saved analysis | A, B, scoped parts of C and diagnostic foundations. | Complete every future evidence family or claim arbitrary device support. |
| Continue PerfettoLab as a diagnostic research project | A, foundation review, then choose one D work package. | Repeat all historical test runs or force every optional source into capture. |
| Improve report usefulness | D6, after verifying actual existing report evidence. | Introduce causal conclusions or require a new recording for each UI iteration. |

Publication and maintenance decisions belong to the original maintainer/contributors. A source-review build can remain valuable with incomplete native packaging. Code handoff does not authorize bypassing recorder contracts, widening data collection or shipping a release. Prior evidence cannot be inherited by a changed APK merely because its marketing version stayed 3.8 (30).

## 4. Track A — establish a reviewable and reproducible baseline

### A1. Determine adoption and publication scope

Review which additions are eligible to share, preserve upstream attribution and notices, establish the rights to new contributions and third-party native dependencies, and review CI workflows, history, traces, logs, local paths, identity and privacy. Keep the original verified engineering snapshot separate from this documentation amendment. Source, APK, research data, native binaries and signing are separate decisions.

**Done when:** maintainer/owner decisions are recorded, a reviewed allowlist contains only eligible files, no automated publish/release is unintentionally triggered, and any amended patch/manifest/links/replay are verified. This is not a prerequisite to studying an authorized local copy.

### A2. Reconcile with upstream

The engineering base is upstream v3.8 at `5555e3a27d43f23ae37c0cbb3ea13f554067fac7`; newer v4.7 release information was reviewed, not its entire source tree. Both upstream and the experimental branch have since developed hardware monitoring and session behavior. Read [UPSTREAM_INTEGRATION.md](UPSTREAM_INTEGRATION.md). Compare implementations, not feature names. Identify changes upstream already supplies; preserve newer user-facing controls, metrics, UI, permission and history fixes. Keep the independently useful diagnostic contracts intact. Choose a smaller monitoring change only where it adds demonstrably distinct semantics.

**Done when:** the exact two source snapshots and proposed delta are identified, integration decisions justified, scoped regressions reproduced, and no upstream fix is silently replaced by an older implementation.

### A3. Native diagnostic reconstruction

The handed-off source excludes both project JNI binaries. It can build an ordinary source-review APK; that is different from a functioning integrated Recorder + Trace Processor APK. Follow [BUILDING.md](BUILDING.md) and [NATIVE_BUILD.md](NATIVE_BUILD.md). Recorder C reproduction previously matched; the processor adapter was checked against pinned headers, but a clean full processor build/link and actual Android loading remain open. Reconstruct the pinned inputs, toolchain, headers, exact integration and build artifacts. Verify JNI entry points, ARM64 ABI, API/runtime, ELF and packaged 16 KiB compatibility, hashes, notices and the actual process that loads the code.

**Done when:** a clean integrated candidate has reproducible inputs and reviewed notices, native load and scoped runtime behavior are demonstrated, or the contribution is explicitly retained as source-only. Do not distribute archived local binaries by default.

### A4. Protect the original product

Verify existing overlay controls, FPS providers, session history, settings, permission flows, foreground transitions and exports on the chosen integration. Advanced diagnostics should never make the original monitor unusable on Android 8–9, non-ARM64 runtimes, or a device without qualified Perfetto.

**Done when:** existing functionality is preserved on the selected baseline and advanced features degrade explicitly rather than crash, fabricate observations or demand unnecessary privileges.

## 5. Track B — finish qualification of the existing adaptive recorder

The key remaining work is not inventing another recorder. The shared engine already implements modern session-specific and restricted legacy B2 strategies. The legacy problem was that older Perfetto lacks the modern exact visibility contract; B2 combines a connection-owned positive statistic, ordered lifecycle observations and an independent observer before and after release. A global idle count, Binder exit or output size alone does not prove ownership. Earlier Huawei five-second natural/scripted runs, a retained short trace and a partial report showed important progress; the final VMStat Contract does not inherit those results. A later parser problem also showed why resource access must be checked in the actual recorder execution context. See [QUALIFICATION.md](docs/perfettolab/QUALIFICATION.md) before physical work.

| Step | Purpose and concrete method | Acceptance / stop |
|---|---|---|
| B1. Runtime admission, no capture | Inspect actual ConsumerPort peer, boot/epoch, journal, idle state, Binder exit, and fresh resource route. Qualify PSI_V1 or VM_QUIET_V1 rather than inferring support from a shell dump. | Recognized required values, valid units and freshness, eligible strategy, no unresolved claim. Invalid, stale or missing required observations stop work. |
| B2. One sustained 30-second Diagnostic attempt | Preserve the prior artifact and receipt; use an eligible build/configuration/target and the documented resource policy. Record the actual profile, start/stop, producer evidence, native receipt, worker identity and output. | Full requested interval within limits, qualified release and journal retirement, exact retained/worker input identity, report with honest family coverage. Do not repeat uncertain dispatch or clear claims manually. |
| B3. Conditional 60 seconds | Only after B2, same boot, target, profile, sources and resource strategy, verified previous exports, stable headroom and no guard warnings. Historical 30s size gate: <=51,611,392 bytes; historical 60s ceiling 120,000,000 bytes. | Change duration only; verify trace/release/retention/analysis. A failed size, resource or lifecycle gate ends this progression. These bounds are historical scoped qualification constraints, not generic new product limits. |
| B4. Ordinary cancellation | Qualify a normal user cancellation separately from scripted debug cancellation. Compare original trace/receipt/digest before and after. | Verified owned release, no cancelled replacement, previous artifact preserved, subsequent admission according to contract. |
| B5. Actual active process interruption | Only in an approved dedicated test, establish dispatch/start before process termination; examine durable ownership, same-boot refusal and separate later-boot recovery. | Correct fencing when release is uncertain. Prior pre-binding death tests did not prove active capture death handling. A new process or Binder exit does not establish recorder cleanup. |
| B6. Modern path regression | Qualify current shared resource and native changes on an exact-session peer with current candidate identity and suitable workload. | Modern sustained trace, receipt, release, retention and relevant cancel/export observations. Legacy success does not qualify modern behavior and vice versa. |
| B7. Report and custody closure | Cold reopen and export selected valid reports, compare exact trace/report identities and exported data. Test interrupted publication where supported. | No forgotten/replaced prior valid data; no stale report presented as latest attempt; explicit incomplete family status; scope of qualified classes/profiles recorded. |

If a recorded trace parses but has no target rows, determine whether its required sources, target lifetime and coverage were actually captured. That is not a reason to report a fabricated zero or repeat an expensive recording without a specific evidence gap. Keep production legacy dispatch restricted where the required contract is unqualified.

Longer 120/180-second and potentially 300/600-second captures were aspirations, **not verified capabilities**. They belong after representative sustained qualification and a separate measured storage/overhead/resource decision. Higher duration does not justify relaxing the memory, integrity or ownership fences.

## 6. Track C — monitoring and adaptive initialization

The recorder is only one path. There is independent value in the live hardware work.

- **CPU:** preserve system utilization by counter deltas, per-core observations, CPU frequency policy membership and units. CPU frequency is not CPU utilization; an offline core or counter reset is not evidence of zero load. Compare against independent samples with known sampling windows, permission state and cost. A properly exposed policy timeline may be valuable, but per-core backend data does not mean a complete user-facing graph exists.
- **GPU:** distinguish a reported absolute percentage, KGSL busy/total ratio and per-UID work, along with different vendor/kernel interfaces. Detect accessible actual sources and interpret semantics before ranking or applying a fallback. Test a representative driver and denied/zero-denominator/reset cases. Never present two different scopes as interchangeable utilization.
- **Thermal, battery and hardware:** keep sensor meaning, sign and units explicit; assess vendor labels and access routes. A reading named CPU temperature can be a zone with other meanings. Expose unavailable status instead of a misleading numeric default.
- **Persistent capability profile:** discover stable hardware, policy and candidate sources on first setup or deliberate refresh. Version and bound the stored observations; invalidate by meaningful app/runtime, hardware/software, permission or route transitions as appropriate. Revalidate dynamic access, peer/boot and counter baselines at operation time. Avoid exhaustive startup scanning. A cached success cannot authorize recording.
- **SurfaceFlinger and foreground identity:** choose the correct source and target lifetime, distinguish frames associated with a display from internal buffer activity, and preserve source scope. Test app switches, transient system surfaces and foreground attribution; avoid vendor-wide exclusions when actual identity can be determined.
- **UI, sessions and export:** map existing metrics to visible cards, histories, CSV and charts with units, sampling coverage and unavailable state; reconcile upstream versions before duplicating features. Measure the monitor's own CPU, memory, IPC, power and frame-time effect with comparable conditions rather than assuming it is free.

Acceptance for each item is a narrow semantic contract, independent control/reference, actual runtime access where relevant, and a user-visible result that matches the claim. Prioritize unresolved gaps that matter to the chosen product.

## 7. Track D — continue the broader diagnostic research vision

This is the largest unrealized scope. Do not restart the entire historical program. Earlier Phase 03–05A foundations and selected Phase 05B results are already available in source and research guides. Each further investigation should declare its question, eligible input/source, target and time semantics, independent reference, resource envelope, typed output, failure criteria and stopping rule before adding implementation.

### D0 / Phases 03–05A — preserve the existing foundations

**Question:** Can a saved or newly captured trace be transformed into a reliable bounded diagnostic report?

An implementation already exists: local Trace Processor, guard and worker contracts, target resolution, SQL, explicit half-open windows, row retention, trace-health counters, typed records, report provenance and saved-trace independence. Research on presentation stages showed why attribution, duplicate events, gaps and health matter. Future additions inherit these contracts; do not replace them with ad hoc SQL and free-form conclusions.

**Acceptance:** reproduce selected existing synthetic/reference projections with the expected units, NULLs, ordering/multiplicity, health and bounded export. Reuse a legally available frozen input/fixture. Preserve known negative/partial cases. See [diagnostic foundations](docs/perfettolab/DIAGNOSTIC_FOUNDATIONS.md).

### D1 / Phase 05B — CPU execution, scheduling and blocking

**Question:** Where did the selected target threads spend their time around a slow frame or interval, and which observations can support a CPU-related hypothesis?

Prior work distinguished running, runnable/preempted, sleeping and blocked states; positive-duration intersections; CPU placement and policy; candidate competing execution; wakeup ambiguity and window-local attribution. The Standard host comparison reproduced 637 selected rows; earlier physical saved analysis reproduced Scheduler-3 and Blocking rows for a separate scope. These are not an implemented comprehensive scheduler diagnosis.

A continuation might first establish per-thread and per-core runtime versus runnable delay by half-open interval; then investigate blocking, wakeup and competing activity with appropriate scheduler evidence. Keep CPU affinity, CPU placement and frequency distinct; do not equate a thread-state label with what caused a frame. Apply typed output, independent interval calculation, synthetic edge cases (touching bounds, duplicate states, gaps, PID/TID reuse, unknown state), and measured result/worker bounds. Integrate only the proven projection into reports with evidence eligibility and limitations.

**Acceptance:** an independently reproduced named projection, coverage/attribution verified, cost measured, unavailable results preserved, and a report explaining observations without assigning unsupported cause. [Phase 05B](docs/perfettolab/PHASE05B.md).

### D2 / Phase 05C — memory and resource diagnostics

**Question:** During a selected gameplay interval, is relevant target or system memory evidence available, and what pressure/reclaim/swap behavior was actually observed?

The existing resource guard is for admission/safety, not a target memory diagnosis. It includes bounded processing and source-specific resource observation. Extend the analytical side separately: identify process memory observations, units, cadence, lifetime, system-level reclaim and swap, and limits of any trace event. Qualify counter semantics before differencing; keep app/system/PSS/RSS or allocator quantities distinct. Do not infer target memory pressure from a system-wide VMStat change alone.

**Acceptance:** independently validated typed memory projections from eligible evidence, correct temporal/process attribution, coverage and freshness; no success fabricated when the trace lacks inputs. Record extra capture/storage/worker cost before requiring new sources.

### D3 / Phase 05D — graphics, rendering and presentation

**Question:** Is slow visible frame pacing associated with presentation timing, rendering pipeline activity, or another measured event?

Earlier studies considered SurfaceFlinger, FrameTimeline, BufferQueue acquire/queue/dequeue, fence/rendering markers, graphics API and vendor GPU instrumentation. Presentation ownership and track identity vary by runtime. FrameTimeline may not exist on older Android; a kernel counter or graphics marker may be optional. Resolve the selected surface/process lifetime and distinguish queued, acquired, rendered and presented events. Compare timestamp/duration semantics against independent evidence. Limit GPU claims to the actual domain, and treat EGL/GLES/Vulkan instrumentation research as conditional rather than a requirement on every device.

**Acceptance:** repeatable presentation intervals and explicit source/identity evidence, verified coverage and health, correct missing-source behavior, and a bounded cost for richer capture. A mean FPS, acquisition cadence or high GPU percent alone is not a causal diagnosis.

### D4 / Phase 05E — cross-system evidence correlation

**Question:** Which events co-occur in a slow interval, and does the evidence support a diagnostic hypothesis?

Combine only independently qualified data families over the same trace, clock, target lifetime and explicit window boundaries. Example: a long presentation interval and runnable delay in a specific target thread may support investigation of scheduling delay; it does not prove that the thread caused the delayed frame. Establish whether join relationships are direct, temporal, inferred or absent. Preserve conflicting signals and health gaps. Prefer a small deterministic, explainable correlation model to speculative classification.

**Acceptance:** independently reproduced cross-family joins, negative controls (unrelated process, mismatched lifetime, missing source, coincident but irrelevant events), bounded output/resources and explicit observation vs hypothesis vs corroborated causal evidence. No cross-session temporal correlation without a valid common clock and workload evidence.

### D5 / Phase 05F — integrated verification

**Question:** Does the selected end-to-end diagnostic chain produce correct, reproducible, affordable results in a realistic Android runtime?

Build a coherent set of reviewed synthetic or shareable fixtures and representative physical cases. Pin parser, SQL, inputs, expected projections and candidate identity; test negative controls, truncated/partial traces, unavailable inputs and guard stops. Separate exact numeric correctness from runtime compatibility, lifecycle safety, analytical coverage, resource cost and user usefulness. Avoid repeating historical experiments whose only question is already answered; rerun precisely what a changed build or dependency invalidates.

**Acceptance:** evidence ledger links claims to candidate, method and result; relevant runtime plus host tests; no unsafe release/recovery on failure; measured cost; prior artifacts protected. The complete roadmap is not a condition for declaring this bounded test complete.

### D6 / Phase 06 — diagnostic report architecture and presentation

**Question:** Can an unfamiliar user or developer understand the performance observation, evidence and uncertainty without reading raw Perfetto SQL?

The current app has local structured reports, selected families, worker/trace identity and partial-report semantics. The intended richer report would combine overview (capture bounds, target, health), frame pacing/distribution, selected problematic windows, scheduler/runtime/blocking and qualified graphics/memory evidence, then evidence-linked observations and next questions. Provide a source/units/coverage explanation, navigable intervals and meaningful unavailable states. Design the UI around a specific report schema and validated evidence; avoid displaying a plausible diagnosis because the user expects one. Keep selection/reopening/export tied to the exact input and previous-report retention when an attempt fails.

**Acceptance:** a fixture-derived report whose values can be traced to qualified projections, accurate partial/unavailable state, tested saved/reopened/exported identity, useful display and appropriate overhead. A polished report is not proof that every family is qualified. See [report generation](app/src/main/java/org/perfettolab/foundation/ReportGeneration.kt) and [presentation](app/src/main/java/org/perfettolab/foundation/ReportPresentation.kt).

## 8. Track E — optional work with a specific reason

- Storage and capture overhead: historical Diagnostic traces grew rapidly and ftrace/ATrace dominated a large observed example. Separate compressed archive size, raw capture capacity, retained completeness and analysis RAM. Byte-level measure a retained eligible input, then propose a bounded experiment; do not simply increase storage or drop evidence.
- Integration harness: real Android Binder, lifecycle and document-provider tests are useful where host tests cannot prove behavior. Choose a named gap; avoid erecting a separate platform just to repeat already adequate host fixtures.
- Resolution investigation: earlier experiments assessed effective surface/configuration; no generalized in-app scaling feature was shipped. Any resumption must define control/restoration, scope, permissions, actual effective resolution and comparable workload. Do not make it a recorder requirement.
- Additional Android/ABI environments: API 26 core, API 29+ eligible ARM64 advanced diagnostics currently; newer platform behavior, optional counters and missing runtime APIs require evidence. Expanding native ABI or raising minimum support is a separate decision, not a consequence of wanting universal capability discovery.
- Richer UI and longer recordings: choose these only when measured behavior and an identified user need justify their resource and validation costs.

## 9. Working rule for whoever continues

Begin with the smallest useful claim, not the number of phases remaining. Record the existing evidence, specify unresolved question, choose a bounded next test, decide pass/fail/unqualified and stop when answered. A source or advertised method establishes a possibility, a fixture establishes a limited numerical contract, and a physical test establishes behavior only for its exact candidate and context. Preserve history, but never transfer qualification silently. The roadmap remains a reference even if nobody implements another item.
