# DELUSIONS Rust / GPU Texture Experiment

Status: isolated research branch. Nothing in this directory is wired into the production camera path.

## Current baseline

The existing Android photo pipeline decodes JPEG into mutable `ARGB_8888` Bitmap objects, renders AGSL through `GpuLookRenderer`, reads the GPU result back into a mutable Bitmap, then encodes it with `Bitmap.compress()`. The current photo processor has a 16 MP safety cap.

## Experiment goals

1. Measure the cost of the current Bitmap -> AGSL -> Bitmap readback path.
2. Establish a native Rust RGBA8 buffer API with checked dimensions and reusable caller-owned memory.
3. Prototype Android interop without changing CameraX, Compose, or the stable photo saver.
4. Evaluate GPU-resident processing and Android `AHardwareBuffer` interoperability separately from CPU pixel buffers.
5. Only then decide whether a tiled CPU path, GPU texture path, or hybrid path is worthwhile.

## Important distinction

Rust does not itself create or accelerate a GPU texture. Rust owns native CPU-side logic and can call Android NDK / graphics APIs through FFI. GPU work still runs on the GPU through a graphics API or Android rendering stack. AGSL remains an Android-side shader technology unless a separate shader backend is introduced.

The first prototype is deliberately CPU-only and dependency-free. It exposes a small RGBA8 processing function and tests buffer validation. It is not yet a GPU texture implementation and is not connected to the app.

## Planned stages

- [x] Add dependency-free Rust crate and RGBA8 buffer smoke tests.
- [ ] Add Android NDK build integration on this branch only.
- [ ] Add JNI bridge and compare direct native-buffer access against Kotlin Bitmap processing.
- [ ] Prototype GPU resource import / export using supported Android graphics APIs.
- [ ] Measure copies, peak memory, latency, and thermal behavior on a real device.
- [ ] Evaluate streaming JPEG output before attempting 24–50 MP photo processing.

## Safety constraints

- Do not change `main` or the production branch.
- Do not raise the 16 MP production limit in this experiment.
- Do not replace the current photo pipeline until parity, memory, and failure-path tests pass.
- Keep the experiment isolated and removable.
