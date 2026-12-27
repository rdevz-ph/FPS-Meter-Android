# Contributing to FPS Meter / PerfettoLab

This guide concerns the independent experimental PerfettoLab contribution. The original FPS Meter maintainer controls the official repository, issue process, branding and release decisions. This handoff does not establish a new maintained fork or support organization. The original contributor has suspended active development and makes no promise to respond to issues, implement features or maintain the code.

For the original developer's unchanged project policies, see the [official upstream contributing guide](https://github.com/rdevz-ph/FPS-Meter-Android/blob/main/CONTRIBUTING.md). For this proposal, the important addition is an engineering and research handoff process appropriate to a project that records system traces and makes scoped performance observations.

## 1. Select a meaningful contribution

The best first step is to choose an outcome, not attempt to complete the entire roadmap. Examples:

| Contribution | Appropriate scope |
|---|---|
| Improve existing monitoring | Demonstrate the precise metric, units, actual source and sample semantics; check current upstream already has or needs it. |
| Qualify capability discovery | Add a reusable actual-interface, permission or hardware/driver test. Preserve bounded stable profiles and fresh dynamic checks. |
| Reconstruct native diagnostics | Reproduce pinned integrations, ABI and runtime loading; document dependency notices and source-only vs integrated artifact boundaries. |
| Extend analytical SQL | Select a specific measurable projection, define target/window/units/null and health semantics; compare with an independent calculation. |
| Qualify a recorder strategy | Address a stated ownership, lifecycle, resource or recovery evidence gap. Do not enable a path simply because it records bytes. |
| Improve diagnostic reports | Use known typed data/fixtures, preserve input identity, partial/unavailable behavior and evidence provenance. |
| Documentation/translations | Explain implementation and observed scope; use existing resource keys and upstream terminology; never imply unfinished functionality is already supported. |

Read [Project status](PROJECT_STATUS.md), [Architecture](ARCHITECTURE.md), [Roadmap](ROADMAP.md) and [Research index](RESEARCH_INDEX.md), especially if unfamiliar with the previous work. Review the [upstream integration guide](UPSTREAM_INTEGRATION.md) before porting a monitoring or UI feature.

## 2. Build safely and establish the baseline

Use the pinned build inputs in [BUILDING.md](BUILDING.md) (the proposal's verified Gradle daemon used Java 21). Follow the existing [native build guide](NATIVE_BUILD.md) for Recorder and Trace Processor. Compile and run the relevant host tests according to [TESTING.md]. A source-review APK omits both project JNI binaries; do not treat it as a functioning integrated diagnostics artifact.

When integrating with newer upstream, record the exact upstream revision, contribution revision, toolchain and manifest/native dependencies. Use a separate local branch or review tree. Avoid unrelated refactors and duplicate implementations. Preserve valid old artifacts and compare against a pinned baseline; do not mix SDK, native, permissions, configuration and feature changes in one physical comparison if avoidable.

## 3. Evidence standards for code and research

Every meaningful technical claim should have a defined scope. The following progression is useful; a later step does not make unrelated earlier claims true:

1. **Documented / hypothesized:** upstream protocol or Android documentation establishes what may exist.
2. **Discovered:** a recognized method, source or route is exposed by the actual runtime.
3. **Demonstrated:** controlled evidence shows a specific behavior; identify build, input, route and conditions.
4. **Reproduced:** independent fixture or calculation reproduces results with declared semantics.
5. **Integrated:** implementation, tests and user-visible output are connected.
6. **Physically qualified:** actual Android environment demonstrates the specific critical behavior on a named candidate.
7. **Release decision:** scope, defects, notices, support and delivery criteria are explicitly reconciled.

A desktop JVM pass cannot detect all missing Android runtime APIs. An advertised method is not proof of working lifecycle. A valid capture is not necessarily a trace with relevant target evidence. A successful SQL projection is not a complete diagnostic. A report reopening is not proof that exported bytes match. A benchmark across different builds and sessions cannot establish same-build performance parity.

For numerical work specify input digest, processor/query revision, target lifetime, exact time bounds and units, ordered vs multiset comparison, NULL handling, truncation and health. Use independent calculations, negative controls and minimal reproducible fixture inputs. For resource work record process boundary, actual route, elapsed time and bounds. Distinguish raw capture capacity, storage, worker RSS and whole-app memory. For physical work read [qualification](docs/perfettolab/QUALIFICATION.md); run only the representative tests necessary for the changed behavior.

## 4. Architecture invariants that contributions must preserve

- **Capability selection:** choose by actual valid interface, source meaning and qualified behavior, not manufacturer or Android-version label alone. A cached observation is not authority to start recording.
- **Metric integrity:** differentiate CPU load/frequency/scheduling; GPU counter scope and units; thermal readings; system vs target memory. A missing, stale, malformed or inaccessible reading must not become a meaningful zero.
- **Recorder ownership:** verify endpoint, boot/epoch, durable exclusive claim and attempt identity before dispatch. Keep exact-session and legacy B2 evidence separate; independent observer corroboration and connection ownership matter. No automatic retry or strategy switch after uncertain dispatch. Do not weaken safety barriers merely to increase device compatibility.
- **Resource and lifetime:** fail closed on missing required resource evidence, cap output, guard worker time/memory and maintain cancellation/recovery semantics. Process death and Binder exit are not evidence of release by themselves.
- **Trace/report custody:** retain exact bytes and digest only after qualified terminal/release and receipt validation. Preserve prior artifact on failure/cancel. Report eligibility, selected input, worker attempt, retained artifact and export each have identity.
- **Analysis:** use typed evidence with explicit windows, health, attribution and coverage. Never invent a zero or causal diagnosis when evidence is absent.
- **Original functionality:** keep ordinary overlay, settings, history and providers usable when advanced diagnostics are unavailable. Do not require native processing or expanded privileges for basic monitoring.

Treat changes to these boundaries as coherent reviews; tiny commits that independently weaken coupled invariants are not helpful.

## 5. Issue reports and privacy

This experimental proposal has no dedicated guaranteed support queue. Before filing an upstream issue verify that it concerns functionality actually present in upstream; before describing an experimental issue identify the exact candidate and missing capability. Avoid directing an unsupported experimental defect to the official developer as if it were an upstream release bug.

Suggested minimal issue template:

```text
Scope: upstream / experimental contribution / research only
Feature and expected behavior:
Observed behavior and step to reproduce:
Build/revision + relevant runtime/API/ABI (no personal identifiers):
Capability/route/profile and relevant status:
Evidence type: host / synthetic / physical (identify exact scope)
Minimal reviewed output or synthetic reproduction:
Previous artifact preserved? (if relevant):
Unresolved safety/coverage/compatibility limitation:
```

For example, a failed live resource inspection before capture is not a recording failure after dispatch. Report the stage and typed refusal, not just “Huawei recording fails.” For incorrect GPU readings, identify the source type, sampling interval, units and accessible route rather than attach an unrelated list of installed apps.

**Do not publicly attach raw system traces, full logcat, full device diagnostics, thermal dumps, screenshots with personal content, private paths, signing material, credentials, or third-party application/process inventories.** The upstream issue workflow may suggest diagnostics; review and minimize the contents before any authorized sharing. A target-filtered report does not guarantee the raw input contains only that target. Use self-generated, synthetic or clearly licensed and reviewed fixtures; obtain explicit permission before sharing necessary private evidence. See [privacy](docs/perfettolab/PRIVACY.md).

## 6. Proposed changes and review

For a local or future authorized PR, use the maintainer's preferred process. This handoff does not authorize a push, contact or CI action. Before requesting review:

- Describe the user or engineering problem and what was already known.
- Give the small accepted scope, explain design choices and relevant failure cases.
- Identify changed files/dependencies and applicable upstream differences.
- Include relevant test commands, results and exact candidate/environment; label skipped/unqualified cases.
- Explain effects on permissions, resources, privacy, cancellation/recovery, old artifacts and user-visible behavior where relevant.
- Document limitations, evidence that would change the decision and what is deliberately deferred.
- Preserve original notices and resolve rights for new code/data and linked dependencies before publication. Verify source history, allowed files and CI release/upload behavior.

Tests and documentation should be proportionate to the claim, not a parallel development bureaucracy. Prefer reusing reviewed fixtures and contracts over adding redundant work. A change can be valuable without finishing every roadmap phase. Preserve historical evidence even if a later implementation supersedes it.

## 7. Translations and upstream style

Retain upstream strings, placeholders and terminology (FPS Meter, Shizuku, SurfaceFlinger, Vulkan, OpenGL ES); use the [translation template](TRANSLATION_TEMPLATE.md) for existing app localization. Avoid new claims or changed metric semantics in translated labels. Preserve the upstream developer's visual conventions and keep settings/permissions accessible. Documentation of experimental limitations should remain clearly distinguished from the original upstream policies.

Original project: [FPS Meter for Android](https://github.com/rdevz-ph/FPS-Meter-Android). This guide supplements, not replaces, the original maintainer's authority.
