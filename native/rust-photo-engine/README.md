# DELUSIONS Rust / GPU Texture Experiment

Status: isolated prototype branch. This milestone combines a parallel native CPU reference path with an OpenGL ES 3.1 compute-texture path. Nothing is connected to the production camera or photo saver.

## Prototype architecture

- Rust JNI CPU path: checked RGBA8 direct-buffer processing, row-strided images, parallel row tiles, no intermediate Rust-owned image copy.
- GLES 3.1 GPU path: Kotlin creates an EGL context and an RGBA8 2D texture. Source pixels are uploaded once; multiple compute passes operate on the same resident texture; readback is explicit.
- Android instrumentation: compares Rust tiled CPU output with GPU compute output and logs elapsed times for a 512x512 RGBA8 image.
- CI builds the ARM64 Rust shared library, packages the standalone debug prototype APK, and runs Rust tests, formatting and Clippy.

## Important boundaries

This is a real GPU texture/compute prototype, but not a zero-copy camera pipeline. Initial upload and final readback still move pixels between CPU and GPU. It uses GLES 3.1 compute shaders, not AGSL; it does not yet import CameraX buffers or Android HardwareBuffer resources. The GPU path is implemented with Kotlin Android graphics APIs while Rust owns the CPU reference engine and JNI buffer processing. This separation is intentional for the first comparable prototype.

The debug APK includes a separate launcher entry named Rust GPU Prototype. It runs a synthetic 1024x1024 comparison of Kotlin CPU, Rust tiled CPU and GLES compute, with upload, compute and readback timings separated. A separate instrumentation test source is retained for deeper automated device testing, but the fast CI artifact currently builds the standalone debug app. Timing is exploratory, not a performance claim: CPU timing measures one tiled exposure pass; GPU timing includes upload and two compute passes but excludes readback.

## Next milestones

1. Keep intermediate GPU effects resident in one texture and avoid readback between passes.
2. Keep CPU processing row-tiled and parallel with caller-owned direct buffers.
3. Add a fair benchmark with warm-up, repeated runs, upload, compute, readback and peak-memory measurements.
4. Evaluate Android HardwareBuffer import/export so camera or decoder surfaces can become GPU resources without CPU staging copies.
5. Add tiled/streaming image decode and JPEG output; do not raise the production 16 MP cap before memory and image-parity validation.
6. Compare visual output, latency, peak memory, thermal behavior and failure handling against the existing DELUSIONS pipeline.

## Build and test

- Rust tests: cargo test --manifest-path native/rust-photo-engine/Cargo.toml --all-targets
- Rust formatting: cargo fmt --manifest-path native/rust-photo-engine/Cargo.toml -- --check
- Rust lint: cargo clippy --manifest-path native/rust-photo-engine/Cargo.toml --all-targets -- -D warnings
- Android compile: :app:assembleDebug
- Device test: install the debug APK, open the separate Rust GPU Prototype launcher entry, and tap RUN CPU / GPU COMPARISON on a GLES 3.1 device.

## Safety constraints

- Do not change main or production branches.
- Do not raise the production 16 MP limit.
- Do not connect this path to normal camera capture until parity, memory, performance and failure-path tests pass.
- Keep the experiment isolated and removable.
