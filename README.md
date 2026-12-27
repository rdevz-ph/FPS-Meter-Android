# FPS Meter / PerfettoLab — experimental performance diagnostics contribution

**Source handoff • development suspended at VMStat Contract • based on FPS Meter v3.8 • not an official release**

This repository snapshot is an independent, AI-assisted contribution to [FPS Meter for Android](https://github.com/rdevz-ph/FPS-Meter-Android), created by Romel Brosas. It preserves the original application, attribution and license notice. PerfettoLab is the name used for the research and diagnostic architecture developed alongside the contribution; it is not a separately released product, an endorsement by the original developer, or a commitment to a new maintained fork.

The contributor originally set out to add CPU and GPU usage to a live gaming overlay. The work grew into a substantially broader engineering and research project: **live hardware monitoring, adaptive Android capability discovery, protected Perfetto recording, an integrated local Trace Processor, and structured performance diagnostics**. The ambition was to make system-level evidence available on the phone itself, rather than require every user to extract a trace, move it to a computer and interpret raw SQL.

Development was suspended in December 2026. The project is not production-ready as a whole, and no ongoing development, support or maintenance is promised. The intent of this handoff is to preserve useful technical work so the original maintainer or future contributors can selectively study, adopt, adapt or continue it.

## What problem does PerfettoLab solve?

An overlay showing 30 FPS or high CPU/GPU utilization is useful, but cannot by itself explain a stutter. For example, a long presentation interval could coincide with a thread waiting to be scheduled, CPU execution, synchronization, rendering activity or a different system condition. A hardware reading can be system-wide, per-engine or per-UID. An event associated with a buffer is not necessarily a displayed frame. PerfettoLab attempts to collect and interpret *available, attributable evidence*, not infer a universal cause from an average.

The envisioned workflow is:
- Use FPS Meter as an ordinary performance overlay.
- Discover which hardware, permissions, system service and trace capabilities the current device actually has.
- If a managed capture strategy can be qualified, record a bounded Perfetto system trace; independently allow a compatible saved trace to be analyzed.
- Process that trace with a local isolated native worker, fixed SQL, explicit target/time windows, and bounded memory, output and time.
- Present a structured report distinguishing measured observations, missing or degraded evidence, and questions that still require investigation.
- Keep trace, analysis, report and export identity linked, and retain the previous valid artifact when a new attempt fails.

Only the implemented and qualified portions of that workflow are present today. The [roadmap](ROADMAP.md) explains the intended richer CPU, memory, graphics and correlation diagnostics and how to continue them without starting over.

## What changed relative to the original v3.8 base?

| Area | Added / extended by the experimental contribution | Important boundary |
|---|---|---|
| CPU monitoring | Interval utilization from counters, per-core observations, frequency policy discovery and selected overlay/session/readouts. | Frequency, utilization, policy and scheduling are distinct; backend state is not a complete per-core timeline UI. |
| GPU monitoring | Capability-aware source selection, vendor interface observations and typed GPU measurement interpretation. | Device-wide busy, absolute percent and UID work are not interchangeable. Physical calibration across drivers is incomplete. |
| Device initialization | Bounded discovery, versioned persistent profiles, deterministic source resolution and dynamic route, permission and counter checks. | Cached capability is a hint; live access and resource/ownership admission must be current. Not all observations have dedicated UI. |
| Managed recording | Native ConsumerPort integration, Shizuku/Binder user service, modern exact-session route and restricted legacy B2 connection-owned trial. | A service method advertisement is not proof of session ownership or release. Unqualified legacy dispatch remains restricted. |
| Safety and custody | Exclusive durable journal, operation/peer/boot identity, resource admission and guards, cancellation/recovery rules, bounded trace output, receipt/digest checks and protection of previous valid artifacts. | Actual active-recording interruption and sustained final-candidate legacy behavior remain unqualified. |
| On-device Trace Processor | Native adapter and isolated supervised analysis with fixed SQL, typed extraction, eligible target/trace windows, resource guards and trace-health checks. | Native runtime binaries are omitted from this source proposal. Successful source assembly does not mean integrated diagnostics are runnable. |
| Diagnostic and report foundations | Selected scheduler, blocking and presentation projections, local persisted reports, partial/unavailable states, artifact selection, reopening/export logic. | A successful report can be partial; comprehensive root-cause diagnostics, memory/graphics correlation and richer report UI are not complete. |
| Research and verification | Independent reference comparisons, historical platform/Perfetto investigation, host/synthetic tests, selected physical evidence and documented continuations. | Results are scoped to the actual input, build, runtime and tested claim. Private raw traces/rows and local logs are not included. |

Newer upstream releases have independently advanced several monitoring and UI features. The table compares the experimental work to its *pinned v3.8 base*, not to the entire current upstream product. [Upstream Integration](UPSTREAM_INTEGRATION.md) explains how to judge distinct contributions without discarding improvements already made upstream.

## How the components fit together

```text
Original monitoring / session UI
           |
   Device capability discovery
     /                    \
Live metric resolver       Diagnostic admission
CPU/GPU/thermal/etc.       saved trace OR managed capture
     |                              |
    UI                       modern / legacy B2
                                    |
                         verified release + retained bytes
                                    |
                         bounded local Trace Processor
                                    |
                     typed evidence + target + health
                                    |
                     saved report / user-directed export
```

The recorder vision is a shared architecture supporting the capabilities it can verify, not a collection of model-specific workarounds. A compatible modern Android device may qualify an exact-session recording; an older service may qualify a connection-owned path under more restrictive safeguards. A device with neither may still monitor or analyze eligible existing traces. See [ARCHITECTURE.md](ARCHITECTURE.md).

## Compatibility and current evidence

- Original/core app boundary: Android 8 (API 26), with permission-dependent functionality. Advanced diagnostics are intended for compatible Android 10 (API 29)+ ARM64 runtimes with the native components and appropriate access. These are necessary boundaries, not a compatibility promise.
- Earlier Samsung Galaxy A15 candidates demonstrated short modern recordings and retained diagnostic traces. Huawei Nova Y63 (Android 12, historical Perfetto v15) exposed an older lifecycle contract, resulting in B2 research and selected short retained capture/release evidence; ordinary longer legacy recording and active interruption remain open. Honor and other supplementary device observations informed source/layout variation; they do not qualify the integrated recorder on those devices.
- Earlier Samsung and Huawei candidates separately reproduced 141 scheduler, 48 presentation and 51 blocking rows against frozen references (240 exact rows per device). They were distinct builds, so this is neither a same-build speed comparison nor proof of all diagnostic families.
- The preserved source-only engineering snapshot passed 155 JVM tests across 31 suites, assembled a debug APK and replayed its reviewed source set. Private VMStat Contract host and archived-input evidence is stronger in several areas but different in scope; its final live resource route remained unqualified.
- The native recorder was independently reproduced; the processor adapter was checked against pinned headers, with a separate private integrated APK packaging check. A clean linked Processor reconstruction, actual integrated runtime execution and native redistribution notices are still open.

For precise implementation status vs evidence, read [PROJECT_STATUS.md](PROJECT_STATUS.md). For test boundaries and remaining device qualification, see [TESTING.md](TESTING.md) and [QUALIFICATION.md](docs/perfettolab/QUALIFICATION.md).

## Build and review the contribution

Start with [BUILDING.md](BUILDING.md); use [NATIVE_BUILD.md](NATIVE_BUILD.md) for native reconstruction and scope. The source-only build excludes the two project JNI libraries and should not be offered as a complete advanced diagnostics APK. Do not use official FPS Meter download assets as if they contain this contribution. Official downloads, signing and release history belong to the [original project](https://github.com/rdevz-ph/FPS-Meter-Android/releases).

This handoff is a documentation and source-review candidate, pending approval of contribution rights, linked notices, privacy and publication/CI boundaries. It does not include raw on-device traces, unreviewed diagnostic dumps, private signed APKs or personal evidence. A system trace may contain non-target observations even when analysis is restricted to one app. See [privacy](docs/perfettolab/PRIVACY.md), [license](LICENSE) and [third-party notices](THIRD_PARTY_NOTICES.md). No new licensing grant or publishing authorization is implied by these documents.

## Developer reading guide

| If you want to… | Read first |
|---|---|
| Understand what exists and where the project stopped | [Project status](PROJECT_STATUS.md), [contribution release context](RELEASE.md) |
| Understand how or why it was designed | [Architecture](ARCHITECTURE.md), [research index](RESEARCH_INDEX.md) |
| Understand its origin and development history | [Contribution changelog](CHANGELOG-PERFETTOLAB.md), [inherited upstream changelog](CHANGELOG.md) |
| Build and test | [Building](BUILDING.md), [native build](NATIVE_BUILD.md), [testing](TESTING.md) |
| Extend diagnostics or recording | [Roadmap](ROADMAP.md), [diagnostic foundations](docs/perfettolab/DIAGNOSTIC_FOUNDATIONS.md), [Phase 05B](docs/perfettolab/PHASE05B.md), [qualification](docs/perfettolab/QUALIFICATION.md) |
| Adapt to current upstream | [Upstream integration](UPSTREAM_INTEGRATION.md) |
| Report issues, review or contribute | [Contributing](CONTRIBUTING.md), [experimental limitations](docs/perfettolab/EXPERIMENTAL_LIMITATIONS.md), [privacy](docs/perfettolab/PRIVACY.md) |

**The project does not require the maintainer to adopt the whole vision.** An independently useful improvement to existing FPS Meter monitoring can be considered on its own. An integrated diagnostic engine deserves a separate, coherent review of its native, resource, ownership and provenance boundaries. The roadmap is the record of what could be built, not a promise that it will be built.
