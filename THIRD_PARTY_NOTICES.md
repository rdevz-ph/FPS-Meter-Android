# Attribution and review

The upstream MIT [LICENSE](LICENSE) applies to the original FPS Meter source. Upstream origin is `rdevz-ph/FPS-Meter-Android`, revision `5555e3a27d43f23ae37c0cbb3ea13f554067fac7`. Copyright (c) 2026 Romel Brosas. Contributor terms for the added implementation and adapted materials require owner and maintainer review.

Perfetto v59.1 is an Apache-2.0 project. Its [license text](native/trace-processor/PERFETTO-LICENSE) accompanies the local Trace Processor adapter proposal. Its linked third-party dependency closure and applicable notices require further review before binary distribution. The declared Gradle dependencies and Gradle wrapper retain their own license and notice terms. Resolve ordinary build dependencies through the declared package repositories.

| Material | Provenance and notice treatment |
|---|---|
| Existing Android application, UI and artwork | Preserved upstream v3.8. Retain original notice, attribution and asset provenance. Use upstream naming in the integration. Seek clarification for any asset whose rights are unclear. |
| Added code, tests, SQL, documentation and JNI adapters | Proposed original or adapted contributions, developed with AI assistance. Confirm terms and contributor authority for eligible original work. The inherited MIT license remains in place. An existing third-party license continues to apply to derivative or incorporated source. |
| Perfetto release | v59.1, commit `1e9c61e9844affd7dccd3d42d9ea9f3a3d10cf6d`. Preserve the Apache text and applicable notices and mark modifications where required. See [Native build](NATIVE_BUILD.md). |
| Trace Processor build closure | The saved link includes Perfetto, SQLite, Abseil, libbacktrace, Chromium zlib, zstd, LLVM demangle, Expat and RE2. Generated objects, their source pins and compiler runtime terms need a final link inventory. Record exact contents and include applicable notices before distributing binaries. |
| Android, Gradle and test dependencies | Version catalog, wrapper checksum and Gradle build files specify retrieved inputs. Inspect AndroidX/Compose, Kotlin, Shizuku, JUnit and JSON coordinates and their respective licenses for distribution. No private dependency cache, toolchain archive, keystore, trace or prebuilt JNI library accompanies the proposal. |

The intended terms for eligible original additions are MIT-compatible, subject to review of actual contributor authority. This proposal makes no new claim of ownership or final license grant for third-party or unresolved sources. [MIT terms](https://opensource.org/license/mit) · [Apache 2.0 terms](https://www.apache.org/licenses/LICENSE-2.0)

