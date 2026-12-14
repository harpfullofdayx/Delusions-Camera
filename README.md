# DELUSIONS

Android camera application built with Kotlin, Jetpack Compose and CameraX.

## Current testing build
- App version: 0.25.4
- Version code: 76
- Build: B248
- Channel: TESTING · Icon Refresh
- Package: `com.delusions.camera`
- Minimum Android: API 26
- Target Android: API 35
- Java: 17

## Branding
- New marble-portrait launcher icon.
- Adaptive icon uses the approved artwork on a black background.

## Build and distribution

**Important: this section describes the current `main` branch only.** At the time of this audit, `main` still contains the one-time `.github/workflows/unpack-archive.yml` workflow. It is not an APK build workflow. The manual Gradle verification workflow exists on `maintenance/gradual-fixes`, not on `main`.

On `maintenance/gradual-fixes`, `.github/workflows/verify-build.yml` can be started manually with `workflow_dispatch`. It runs `:app:assembleDebug` as a build check; it does not publish an APK or create a release. Do not confuse this verification workflow with the separate historical APK release workflow.

Persistent signing is configured separately through repository Actions secrets. Without those secrets, a debug build uses the temporary runner debug key and is not guaranteed to install as an in-place update.

## Branch map and repository audit

Audit date: **2026-12-14 (UTC)**. Branch dates below use the first relevant commit or the exact commit used as a branch point. Git does not store a reliable branch-creation timestamp, so these are commit dates, not claims about the precise moment a branch name was created.

### Branch order

1. **`main`** — source baseline imported on 2026-12-14 at 15:45 UTC. This is the default/stable reference branch. Keep it free of experimental refactors until changes are reviewed and deliberately merged.
2. **`audit/build-check-v0.25.4`** — first audit commit on 2026-12-14 at 15:58 UTC. A historical, isolated check that the imported v0.25.4 source could build. It is not the active development branch.
3. **`maintenance/gradual-fixes`** — maintenance work began on 2026-12-14 at 16:09 UTC. Branched from the main source line. Contains gradual fixes for workflow hygiene, privacy-safe diagnostics, CameraX lifecycle, gallery storage, preview/photo parity, memory limits, Library query behavior, tests and small extractions from large Kotlin files. This is the maintenance baseline and remains separate from main. As of this audit, it is one documentation-only commit behind main because this branch map was written directly to main; its app-source changes remain isolated.
4. **`backup/pre-look-refactor-2026-12-14`** — safety snapshot created from the maintenance branch head at 2026-12-14 16:29:59 UTC. It preserves the exact pre-Look-refactor state. Treat as read-only: do not develop on it or move its head.
5. **`refactor/look-modules`** — experimental refactor line started from the backup snapshot on 2026-12-14 at 16:39:50 UTC. This is where Look extraction and related structural changes belong. It currently contains the first isolated `NEGATIVE` Look module. It must not be merged into main or maintenance until reviewed and verified.

### Branch responsibilities

| Branch | Role | Change policy |
|---|---|---|
| `main` | Stable source baseline and default branch | Merge only reviewed, intentionally approved work |
| `audit/build-check-v0.25.4` | Historical build audit | Keep for reference; no ongoing feature work |
| `maintenance/gradual-fixes` | Gradual bug fixes and maintenance | Continue maintenance work here; keep separate from main |
| `backup/pre-look-refactor-2026-12-14` | Pre-refactor rollback point | Read-only; never use as a work branch |
| `refactor/look-modules` | Isolated Look and pipeline refactoring | Experimental; small commits, verify before promotion |

### Rollback and promotion rules

- For a failed Look-refactor experiment, revert the relevant commit(s) on `refactor/look-modules`. If the whole experiment must be abandoned, restore work from `backup/pre-look-refactor-2026-12-14`.
- Never reset, force-push, or otherwise move the backup branch.
- Do not merge the refactor branch into maintenance or main just because the code has been moved into separate files. First inspect the diff, run the available build/tests, and validate camera/photo behavior on a device.
- Keep `main`, maintenance work, backup snapshots and experimental refactors separate. A branch being newer does not automatically make it more stable.
- Branch status and dates in this section are an audit snapshot. Update this section whenever a branch is promoted, retired, or replaced.

## Project structure
- `app/` — Android application source and resources
- `docs/` — technical architecture, effect and UI documentation
- `.github/workflows/` — APK build workflow
- `BUILD_INFO.txt` — current build metadata
- `CHANGELOG.md` — recent project changes

Physical-device testing is required for camera behavior, AGSL preview parity and performance validation.
