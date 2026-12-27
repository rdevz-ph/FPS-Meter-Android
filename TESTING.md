# Testing and evidence guide

Use [Building](BUILDING.md) for Gradle, Java and Android SDK. From the repository root run `./gradlew :app:assembleDebug :app:testDebugUnitTest` on a POSIX shell or `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` in Windows PowerShell. Use `--offline` if dependencies are already resolved. XML results are under `app/build/test-results/testDebugUnitTest/`. Debug signing uses a development keystore.

## Available regression scope

| Evidence | Scope |
|---|---|
| Verified source-only engineering snapshot | **155 JVM tests across 31 suites**, offline debug assembly and v2 signature verification. The documentation amendment preserves the assembled source and test inputs. The APK excludes both diagnostic JNI libraries. |
| Accepted full baseline | 218 JVM tests in 43 suites and 128 native sanitizer/lifecycle cases. Separate historical runs include resource replay and 27 recording configuration comparisons. These numbers describe the private baseline, with frozen device-derived inputs outside the contribution. |
| Current certificate and manifest | Verify min SDK 26, target SDK 36 and 3.8(30) with Android Build Tools. Four AndroidX graphics ABIs do not establish recorder or Trace Processor runtime support. |
| Native checks | ARM64 managed recorder reproduces the accepted bytes. The host descriptor reader sanitizer test exercises regular-file, offset, interrupted read, partial read, size and failure boundaries on Linux or WSL. The processor adapter passed a syntax check against pinned headers and archived generated flags. A separate private assembly verified the packaged archived JNI checksums. These checks leave a clean processor link and actual Android diagnostic execution open. |
| Physical | Earlier candidate-specific observations summarized in [qualification](docs/perfettolab/QUALIFICATION.md). A host test or library linker check does not replace them. |

Run the portable host check with `bash native/trace-processor/tests/run-host.sh /tmp/fpsmeter-native-test`. Android binaries, pinned processor integration and sanitized source builds have separate validation steps in [Native build](NATIVE_BUILD.md). The archived 128-case protocol suite used native lifecycle requests and fault injection against its matching fixtures. The public host check covers the descriptor boundary and does not claim those 128 cases.

## Verification ladder

1. **Source and build.** Apply the intended patch to the pinned base and compare the resulting file manifest. Use the pinned Java 21 Gradle daemon described in [Building](BUILDING.md), even if an upstream setup allows another JDK. The verified offline debug build completed with Kotlin compiler fallback after daemon access failed. Record that environment separately from the result.
2. **Host behavior.** Run the included JVM and descriptor tests and record the suite, inputs, failures and withheld data. Qualify arithmetic, source/identity checks and failure branches with deliberately constructed cases. Preserve the separation from the historical private suite.
3. **Native link and packaging.** Follow [Native build](NATIVE_BUILD.md). Verify toolchain, API, ABI, ELF load alignment, dependencies and JNI exports, then check that both reviewed project libraries appear at their intended APK paths. Package success establishes artifact custody and structure. Android loading, actual calls and recovery need runtime observations.
4. **Android runtime and physical evidence.** Check the installed APK identity, eligible ABI/API/permissions and real recorder route. Begin with read-only admission and the smallest eligible test. Preserve previous artifacts and stop at refusal, stale telemetry, unresolved journal, changed identity or uncertain termination/release. Compare duration, resource bounds, trace/worker/receipt identity, covered sources and report/export before claiming a pass. Different candidates or workloads do not establish controlled performance parity. [Device procedure](docs/perfettolab/QUALIFICATION.md)
5. **Adoption and distribution.** Review licenses, notices, CI, privacy and actual outgoing source and fixtures. Keep release qualification separate from a local build. Avoid sharing generated keys, review APKs, raw traces, logs or native binaries as default test outputs. [Experimental limitations](docs/perfettolab/EXPERIMENTAL_LIMITATIONS.md)

## Regression entry points

- [Capability and telemetry fixtures](app/src/test/java/com/rdevzph/fpsmeter) cover initialization, source resolution, monitoring arithmetic and restricted recording selection. Add table cases for access, source unit, staleness, context changes and missing samples.
- [Acquisition fixtures](app/src/test/java/org/perfettolab/acquisitionresearch) cover owner/observer contradictions, boot and exclusive claim handling, Binder continuity, timelines, decoded receipts, resource envelopes, replay counter layouts and fault outcomes. Synthetic time and boot identities permit deterministic failure tests without touching an actual recorder.
- [Foundation fixtures](app/src/test/java/org/perfettolab/foundation) cover input identity, arithmetic, resource safety, publication, cancellation and exports. The synthetic Blocking projection checks resolved, missing and unbound targets. Maintain a previous valid selection in failure-injection tests and validate the exact byte digest on reopen/export.
- Device-derived extraction, rendering, report, projection and archival fixture suites are omitted or replaced by review-safe assertions as documented by scope. New tests should freeze generated input identity, expected row contracts and deliberate error cases.

## Verify new evidence without overstating it

Use the [Phase 05B guide](docs/perfettolab/PHASE05B.md) for independently computed interval comparisons. First establish correct trace bytes, health and source/runtime compatibility. Compare valid typed rows, including scope and units, against independently expected values. Record the denominator and unavailable evidence.

For acquisition, introduce one failure at a time at pre-invocation, startup, terminal notification, release, cleanup or post-release publication. Check that unresolved ownership cannot permit retry. For memory guards, use synthetic samples and validate stale windows, resets, lower headroom and counter overlap. For export, inject failure and cancellation before and after streaming, and inspect both the caller's success result and the actual destination. Retention, complete extraction, target attribution, resource release and report publication are independent checks.

Run `./gradlew :app:lintDebug` with complete dependencies. Scoped offline lint passed with 221 warnings, three hints, zero errors and zero `NewApi` findings. The external scoped check excluded `androidx.compose.material:material-icons-extended-desktop:1.7.0` and `androidx.graphics:graphics-shapes-desktop:1.0.1` only on the lint classpath. Both were unavailable to unrestricted lint in the offline environment. Report those outcomes separately from full lint and from execution on older Android versions.
