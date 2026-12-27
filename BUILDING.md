# Build FPS Meter

Use the pinned Gradle 9.3.1 wrapper, Android Gradle Plugin 9.1.0, Kotlin Compose plugin 2.2.10, a Gradle daemon JDK 21 and Android SDK platform and build-tools 36. The verified Windows launcher was Android Studio JBR 25. Declare your SDK using Android Studio or `ANDROID_HOME`. The application compiles for API 36, targets API 36 and has a minimum of API 26. Java source and target are 11.

~~~powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
~~~

On Linux or macOS, use `./gradlew`. A fresh Gradle environment resolves dependencies from the repositories declared in `settings.gradle.kts` and the version catalog. Existing local caches can support `--offline`. SQL is checked into `app/src/main/assets`. AIDL runs in the Android build. Use a developer-owned debug signer. Release signing belongs to the upstream maintainers.

Use the Android SDK Manager to install platform 36 and Build Tools 36.0.0. Install a compatible launcher JDK and configure Gradle 9.3.1's pinned daemon criteria with a local JDK 21. The wrapper verifies its distribution using the pinned SHA-256. A clean network build requires Google Maven, Maven Central, the Gradle Plugin Portal and the applicable Gradle distribution/toolchain hosts. No project credential is required for debug. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The independent source review used a cached offline environment and an isolated debug keystore.

To distinguish the assembly modes, inspect APK entries under `lib/arm64-v8a/`. A source-only build can include AndroidX graphics libraries without `libowner.so` and `libperfettolab_tp.so`. Installation or local signing of that APK establishes neither recorder nor processor execution. Review native and Android compatibility before using the diagnostic controls.

## Native development

The application build can assemble its managed code without the two optional local JNI inputs. Recorder and Trace Processor functionality require their respective ARM64 libraries plus a compatible process on API 29 or later. AndroidX graphics libraries for other ABIs cover their own functions. See [NATIVE_BUILD.md](NATIVE_BUILD.md) for the recorder build, processor source provenance and integration limits.

Use a local build scratch directory for generated libraries. Keep trace fixtures, APKs and signing material outside Git. The integrated native build and redistribution gates are recorded in [PROJECT_STATUS.md](PROJECT_STATUS.md).

## Lint

`gradlew.bat :app:lintDebug` uses the normal dependency graph. Earlier private offline checks ran with two desktop lint providers excluded in an external init script. Run unrestricted lint with complete dependencies before treating this as a clean upstream CI baseline.
