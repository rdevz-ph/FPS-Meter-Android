# PerfettoLab contribution history

This is the development history of the experimental contribution based on FPS Meter v3.8. FPS Meter's original release chronology remains in [the upstream changelog](CHANGELOG.md). These entries describe milestones and test scopes, and do not identify official releases. See [Project status](PROJECT_STATUS.md) for the current limits.

## November 2026 — live monitoring extensions

- Expanded the original real-time FPS and thermal investigation to CPU usage, frequency grouping, per-core observations and GPU activity. CPU load derives from interval counters. Clock frequency, grouping, placement and scheduling measure different phenomena.
- Investigated vendor-dependent GPU readings and device telemetry on representative Android configurations. Distinguished source accessibility from meaning, sampling scope and accuracy. Preserved unknown or unsupported values.
- Exercised overlay, session reporting and export during live use. Those observations guided implementation and further questions. Uncontrolled gameplay sessions cannot establish a causal performance benchmark.

## Late November to early December — diagnostic foundations

- Established bounded Perfetto ingestion and SQL extraction for scheduler, presentation, process, memory and trace-health evidence. Defined trace-local identities, half-open windows, typed rows, output limits and resource guards.
- Added structured diagnostic interpretation and persisted reports that carry input and window provenance, scope, coverage and insufficient-evidence states. Phases 04C–04D.1 refined report persistence and presentation. Phase 05A inventoried capabilities and SQL contracts.
- Researched scheduling, blocking, competing execution and query cost in Phase 05B. The selected Standard host comparison matched 637/637 rows. Further fixture-specific comparisons and what they establish are summarized in [the scheduling guide](docs/perfettolab/PHASE05B.md). Richer projections remain future integration.
- Investigated device and resolution-scaling differences using effective surface observations where available. Workload, session and counter differences constrain the comparisons. This work did not produce a general user-facing resolution feature.

## December — architecture and transfer into the application

- AR-00–AR-15 and WP1–WP3 investigated device discovery, adaptive source/configuration selection, attribution, selective processing and proof of recorder ownership. Tracked advertised, configured, started and observed sources independently.
- Adopted targeted modular restructuring with deterministic capability resolution. Retained FPS Meter entry points and added versioned capability observations with live checks of permission, route, peer and resource state.
- Integrated bounded managed capture, a supervised on-device Trace Processor worker and structured report custody. Separated recording release and artifact acceptance from analysis admission, allowing verified traces to survive a withheld analysis. Checked descriptor capacity, sealed byte count, digest and identity at their respective boundaries.
- WP2 reproduced 693 diagnostics and three integrity checks in a selected host case. Selective iteration including CLI row formatting took 117 ms versus 3,029 ms for direct SQL. Downstream calculation, transfer and total time differ from the measured iteration. No native memory saving was established. [Research index](RESEARCH_INDEX.md)

## 20–21 December — runtime corrections and physical evidence

- Earlier Samsung recordings demonstrated selected modern captures. Storage and capture output depended on configuration. The later export work distinguishes raw capture size from archive compression.
- A saved-trace calculation failed on Huawei's Android 12 runtime at an unavailable `BigInteger.TWO` reference. The correction also removed other unsupported exact-conversion calls while retaining exact arithmetic and report/input binding. Desktop JVM success was evaluated separately from Android compatibility.
- Subsequent Samsung and Huawei evidence on respective earlier candidates matched selected frozen projections, with 141 scheduler, 48 presentation and 51 blocking rows on each device. Those are 240 exact rows per tested device within the frozen reference scope, without a controlled performance comparison.
- Reconciled 66 platform findings during the correction and compatibility increments. Nine were already handled, ten code defects were addressed, nineteen needed verification, nineteen were capability-dependent, three were future considerations, two were outside scope and four were informational. Device and Android runtime qualification remains specific to the actual route and tested candidate.

## 21–26 December — adaptive recording and recovery

- Preserved modern exact-session recording and developed the experimental connection-owned B/B2 strategy for restricted service visibility. An owning connection and a separate read-only observer provided contrasting statistics and corroborated scoped release. Global session count and a disconnect alone did not establish release.
- Added durable exclusivity and recovery fences, ordered receipt validation and host failure injection. Corrected Binder death-latch reply and cleanup checks affecting both capture paths. Earlier Huawei tests showed pre-binding process loss, refusal on the same boot and readmission after a verified later boot. Active-recording process death remains a separate qualification.
- Demonstrated earlier controlled five-second legacy Light and Diagnostic V2 captures, qualified normal release, matching analysis input and a partial report. Scripted cancellation and qualified same-boot re-entry have separate evidence. Previous recordings remain protected across failed or unresolved replacements. Full target coverage and every export/receipt check were not established.
- Added short, PSI and conservative VMStat resource strategies with continuous checks. On an earlier resource candidate, a read-only restricted-device inspection withheld sustained capture. Archived Huawei and Honor layouts reproduced a parser rejection of supplemental allocation-stall fields, with Samsung as a control. The VMStat correction recognizes the reviewed variants while preserving required observations and stop rules. Live VMStat, sustained legacy recording and production authorization remain open.

## 26–27 December — preservation and handoff

- Suspended Main Development V2 at VMStat Contract. Its historical verification includes 218 JVM tests across 43 suites, 128 native sanitizer/lifecycle cases, archived layout replays and synthetic sustained-monitor sequences.
- Preserved a separate verified private recovery package and restored a functional Android build. Full APK byte identity remains unestablished. A separate physical backup is pending.
- Prepared the v3.8-anchored source proposal. The engineering snapshot replayed 331 indexed files and passed 155 JVM tests across 31 suites. Native verification reproduced the recorder and checked the descriptor reader, processor adapter and private packaging with the archived libraries. The source-only proposal omits the two JNI binaries, historical device evidence, private archives, owner credentials and local logs.
- Reconciled the v4.7 changelog with the proposal and documented an integration order. Source-level integration, clean native linking, unrestricted lint and current runtime qualification remain open. The handoff does not commit the original contributor to maintenance or support.

The documentation amendment clarifies these boundaries, records the contribution history and expands the architecture, research and continuation guides. It preserves the verified source and test inputs.
