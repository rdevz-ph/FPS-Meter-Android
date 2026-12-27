# Native build and integration

## Managed recorder

The source and adjacent headers are in `app/src/main/cpp/recorder`. Windows example from the repository root with Android NDK r27c installed under `ANDROID_HOME`:

~~~powershell
$ndk = Join-Path $env:ANDROID_HOME 'ndk\27.2.12479018'
$clang = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
$output = New-Item -ItemType Directory -Force 'app\src\main\jniLibs\arm64-v8a'
$options = @('--target=aarch64-linux-android29', '-O2', '-fPIC', '-shared',
    '-Wl,-z,max-page-size=16384,-z,relro,-z,now')
& $clang @options 'app/src/main/cpp/recorder/experiment_c_consumer.c' -o (Join-Path $output.FullName 'libowner.so')
if ($LASTEXITCODE) { throw 'Recorder compilation failed' }
~~~

The handoff replayed this build and matched the archived recorder. Verify AArch64 ELF, JNI exports and `PT_LOAD` alignment. The recorded library uses `libc.so` and `libdl.so` from Android and has a 16 KiB maximum page alignment. Runtime recording still requires a qualified route, service capabilities and ownership and resource safeguards.

## Trace Processor

The local Perfetto v59.1 source release archive identifies commit `1e9c61e9844affd7dccd3d42d9ea9f3a3d10cf6d`. The integrated library links Perfetto's Trace Processor with a project JNI adapter exposing `org.perfettolab.foundation.NativeProcessor`. The adapter validates regular-file descriptors and permitted size limits and performs bounded reads. The accepted integration adds the 120,000,000-byte qualified input limit to the historical descriptor-reader guard.

The validated archival relink used Linux and NDK r27c. The pinned target depends on `//src/trace_processor:lib` and `//gn:default_deps`. Its recorded compiler invocation uses Android API 21 and AArch64. The managed recorder builds for Android API 29, which remains the minimum for the combined app diagnostics. Both recorded libraries used 16 KiB load segment alignment.

### Source build procedure for Linux or WSL

1. Obtain the official [pinned Perfetto source archive](https://github.com/google/perfetto/archive/1e9c61e9844affd7dccd3d42d9ea9f3a3d10cf6d.tar.gz). Verify its revision against the chosen release. The locally preserved v59.1 **ZIP** had commit metadata and SHA-256 `5cf1e8f2fc7ca3552ce2b381934cc75b28292defebb6822a0621d3ee9e24acd4`. Tar/ZIP container digests differ. Extract on a Linux filesystem and keep the source and NDK directories free of private names where practical.
2. Install standard Linux compilation tools, Python 3 and venv, and obtain Linux Android NDK r27c (`27.2.12479018`). Run the pinned tree's `tools/install-build-deps --android` on a network-authorized build machine to provision declared tools and dependencies. Use that revision's installer and verify its declared versions. Look up supported host prerequisites in the [upstream build guide](https://perfetto.dev/docs/contributing/build-instructions).
3. Copy [the adapter and GN target](native/trace-processor/perfettolab_jni) into a directory named `perfettolab_jni` directly at the Perfetto root. Open `tools/gn args out/android-arm64` in that root and set the following, replacing the example absolute paths. Build outputs and flags are local.

~~~gn
target_os = "android"
target_cpu = "arm64"
android_api_level = 21
android_ndk_root = "/opt/android-ndk-r27c"
is_hermetic_clang = false
extra_cflags = "-ffile-prefix-map=/work/perfetto=/src/perfetto -ffile-prefix-map=/opt/android-ndk-r27c=/toolchain/ndk"
extra_ldflags = "-Wl,-z,max-page-size=16384"
~~~

4. Run `tools/ninja -C out/android-arm64 perfettolab_jni:perfettolab_tp`. If a cache or patched toolchain hides a missing dependency, resolve that dependency by its pinned installer declarations. Avoid the archival skip-buildtools-check setting on a fresh machine. Verify that prefix mapping reaches both C and C++ compile commands in generated Ninja rules.
5. Inspect `out/android-arm64/libperfettolab_tp.so` and the recorder library using the NDK's `llvm-readelf -h -l -d -Ws`. Require AArch64, load alignment of at least 0x4000, the JNI exports used by [NativeProcessor](app/src/main/java/org/perfettolab/foundation/NativeProcessor.kt) and [ConsumerPortRecording](app/src/main/java/org/perfettolab/acquisitionresearch/ConsumerPortRecording.java), and no unexpected dynamic dependency. Inspect loadable sections and debug metadata for build paths and private identifiers. Keep original license and author notices. Strip debug information on a copy when appropriate and compare allocated sections.
6. Place both reviewed libraries in the application's local `app/src/main/jniLibs/arm64-v8a/`. Run the application assembly, inspect its packaged native files, then use [Testing](TESTING.md) to qualify loading, bounded ingestion and device behavior. Source build, ABI validation and successful device qualification are separate results.

The recorder reproduction passed. The processor archive relink matched executable sections and differed in debug sections, symbols and build ID. The clean build above remains unverified end to end. Its necessary completion evidence is a resolved link closure with notices, inspected ELF and binaries, an application assembly containing both libraries, and a representative APK/JNI runtime check. No prebuilt diagnostic binary is part of the proposed patch.
