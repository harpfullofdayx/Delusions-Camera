# DELUSIONS Rust / GPU Texture Experiment

Status: isolated research branch. The Rust JNI bridge is compiled and packaged in a CI smoke-test APK on this branch only. It is not called by the production camera or photo pipeline.

## Current baseline

The existing Android photo pipeline decodes JPEG into mutable `ARGB_8888` Bitmap objects, renders AGSL through `GpuLookRenderer`, reads the GPU result back into a mutable Bitmap, then encodes it with `Bitmap.compress()`. The current photo processor has a 16 MP safety cap.

## Experiment goals

1. Measure the cost of the current Bitmap -> AGSL -> Bitmap readback path.
2. Establish a native Rust RGBA8 buffer API with checked dimensions and reusable caller-owned memory.
3. Prototype Android interop without changing CameraX, Compose, or the stable photo saver.
4. Evaluate GPU-resident processing and Android `AHardwareBuffer` interoperability separately from CPU pixel buffers.
5. Only then decide whether a tiled CPU path, GPU texture path, or hybrid path is worthwhile.

## JNI prototype

- Kotlin entry point: `NativePhotoEngine`.
- Native library name: `delusions_photo_engine`.
- JNI accepts a writable direct `ByteBuffer` and processes RGBA8 pixels in place.
- The JNI bridge obtains the direct buffer address and capacity from the JVM; it does not copy pixel data into a Rust-owned Vec.
- The caller must keep exclusive access to the direct buffer during the native call.
- CI builds the `arm64-v8a` shared library, packages it into a debug APK, and uploads that APK as a smoke-test artifact.

This is a CPU direct-buffer prototype, not a GPU texture implementation. It does not yet prove that the full camera pipeline can avoid Bitmap allocations or GPU readbacks.

## Important distinction

Rust does not itself create or accelerate a GPU texture. Rust owns native CPU-side logic and can call Android NDK / graphics APIs through FFI. GPU work still runs on the GPU through a graphics API or Android rendering stack. AGSL remains an Android-side shader technology unless a separate shader backend is introduced.

## Planned stages

- [x] Add dependency-free Rust RGBA8 processing core and stride-aware tests.
- [x] Build an Android `arm64-v8a` shared library with cargo-ndk.
- [x] Add a Kotlin/JNI direct-buffer smoke-test API.
- [ ] Verify JNI symbol binding and direct-buffer mutation on a real Android device.
- [ ] Benchmark direct native-buffer access against Kotlin Bitmap processing.
- [ ] Prototype GPU resource import / export using supported Android graphics APIs.
- [ ] Measure copies, peak memory, latency, and thermal behavior on a real device.
- [ ] Evaluate streaming JPEG output before attempting 24–50 MP photo processing.

## Safety constraints

- Do not change `main` or the production branch.
- Do not raise the 16 MP production limit in this experiment.
- Do not replace the current photo pipeline until parity, memory, and failure-path tests pass.
- Keep the experiment isolated and removable.
