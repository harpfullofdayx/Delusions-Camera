# DELUSIONS Rust / GPU Texture Experiment

Status: isolated prototype branch. This milestone combines a parallel native CPU reference path with an OpenGL ES 3.1 compute-texture path and a debug-only real-photo comparison screen. Nothing is connected to the production camera or photo saver.

## Prototype architecture

- Rust JNI CPU path: checked RGBA8 direct-buffer processing, row-strided images, parallel row tiles, no intermediate Rust-owned image copy.
- GLES 3.1 GPU path: Kotlin creates an EGL context and an RGBA8 2D texture. Source pixels are uploaded once; multiple compute passes operate on the same resident texture; readback is explicit.
- Debug photo harness: choose an image through Android's document picker, decode it with a 1536 px maximum edge, convert it to RGBA8, and run the same source through Rust tiled CPU and GLES compute. The screen displays both outputs and reports upload, compute, readback, pixel-difference and CPU timing.
- Instrumentation test: compares the Rust tiled CPU and GPU compute outputs on a deterministic RGBA8 input.
- CI builds the ARM64 Rust shared library, packages the standalone debug prototype APK, and runs Rust tests, formatting and Clippy.

## Important boundaries

This is a real GPU texture/compute prototype, but not a zero-copy camera pipeline. Initial upload and final readback still move pixels between CPU and GPU. It uses GLES 3.1 compute shaders, not AGSL; it does not yet import CameraX buffers or Android HardwareBuffer resources. The GPU path is implemented with Kotlin Android graphics APIs while Rust owns the CPU reference engine and JNI buffer processing. This separation is intentional for the first comparable prototype.

The debug APK includes a separate launcher entry named Rust GPU Prototype. It can compare synthetic test pixels or process a selected real photo. The photo path is intentionally capped at a 1536 px longest edge to keep the first end-to-end comparison within a conservative memory budget. It applies the same nominal 1.5x exposure on both paths; the GPU applies two resident texture passes (1.25x and 1.2x). Timings are exploratory single-run measurements, not performance claims: they need warm-up, repeated trials and thermal normalization before conclusions.

## Next milestones

1. Add repeated warm-up and benchmark runs, report median and percentile latency, and include peak-memory measurements.
2. Keep intermediate GPU effects resident in one texture and avoid readback between passes.
3. Evaluate Android HardwareBuffer import/export so camera or decoder surfaces can become GPU resources without CPU staging copies.
4. Add tiled/streaming image decode and JPEG output; do not raise the production 16 MP cap before memory and image-parity validation.
5. Compare visual output, latency, peak memory, thermal behavior and failure handling against the existing DELUSIONS pipeline.
6. Only after parity and failure-path validation, prototype an isolated CameraX input path.

## Build and test

- Rust tests: cargo test --manifest-path native/rust-photo-engine/Cargo.toml --all-targets
- Rust formatting: cargo fmt --manifest-path native/rust-photo-engine/Cargo.toml -- --check
- Rust lint: cargo clippy --manifest-path native/rust-photo-engine/Cargo.toml --all-targets -- -D warnings
- Android compile: :app:assembleDebug
- Device test: install the debug APK, open the separate Rust GPU Prototype launcher entry, choose a photo and tap PROCESS PHOTO: RUST CPU / GPU.

## Safety constraints

- Do not change main or production branches.
- Do not raise the production 16 MP limit.
- Do not connect this path to normal camera capture until parity, memory, performance and failure-path tests pass.
- Keep the experiment isolated and removable.
