# Cairn

**Offline-first Android client for discovering, verifying, downloading, and chatting with open-source GGUF language models on-device.**

Cairn runs language model inference locally inside an isolated Android process with zero remote LLM fallback, zero analytics SDKs, and explicit hardware preflight checks before loading weights into memory.

---

## Core Guarantees

- **100% On-Device Inference:** All prompt formatting, tokenization, KV caching, and token generation run locally inside a dedicated `:inference` process (`android:process=":inference"`) with zero network permissions or socket APIs. Automated isolation tests verify zero `java.net`, `javax.net`, or `OkHttp` socket usage during model lifecycle operations.
- **No Silent Cloud Fallback:** Cairn never routes prompts or telemetry to external APIs. Airplane mode disables network actions across the UI while keeping local models, chat history, search, verification, and benchmarks fully operational.
- **Credential & Backup Hygiene:** Optional Hugging Face access tokens (for gated repositories) are wrapped in redacted types, encrypted via Android Keystore AES-256-GCM, stripped before cross-host CDN redirects, never logged, and excluded from Android cloud backups (`android:allowBackup="false"`).
- **Honest Hardware Estimates:** Cairn computes compatibility estimates (`Excellent`, `Good`, `Limited`, `Not recommended`, `Unsupported`) from real RAM, KV-cache footprint, storage, and ARM64 CPU features (`NEON`, `DotProd`, `I8MM`, `FP16`). It never claims an arbitrary model is guaranteed to run.
- **Selective, Verified Model Acquisition:** Downloads target user-selected `.gguf` shard groups pinned to repository commit SHAs rather than cloning entire repositories. Transfers stream to `.part` files with HTTP `206` range resume and verify SHA-256 checksums + GGUF headers before atomic installation.
- **Redacted Local Diagnostics:** Crash reports from uncaught exceptions and `:inference` worker deaths are captured strictly on-device (capped at 5 files) after scrubbing Hugging Face tokens (`hf_*`), bearer headers, emails, and user home paths.

---

## Features

- **Onboarding & Device Profiler:** Inspects physical/available RAM, free storage, ABI, and ARM64 instruction extensions, mapping devices across reference tiers (`Entry 4 GB`, `Mid 6–8 GB`, `High 12–16 GB`).
- **Hugging Face GGUF Explorer:** Searches GGUF repositories with pagination, ETag caching, cached offline fallback, rate-limit handling (`429 Retry-After`), sanitized Markdown model cards (no raw HTML or remote images), and shard-grouped quantization breakdowns.
- **Resumable Download Manager & Local Import:** WorkManager-backed background downloads with Wi-Fi gating, pause/resume/cancel, SHA-256 verification, orphaned `.part` storage cleanup, and zero-permission Android Photo/Document Picker (`OpenDocument`) `.gguf` imports clearly labeled **Unverified source**.
- **Isolated Runtime & Prompt Sandbox:** Out-of-process `InferenceProcessService` bound over AIDL IPC with `IBinder.DeathRecipient` recovery, memory preflight gating, per-model `InferenceConfig` (threads, context length `512–8192`, KV cache type `F16`/`Q8_0`/`Q4_0`, `mmap`, chat template presets, experimental GPU toggle off by default), and an interactive load/sandbox screen.
- **Branching Conversations & Search:** Parent-linked message trees (`parent_id`) supporting response regeneration, sibling branch switching, prompt presets, Markdown/code-block rendering, Room `@Fts4` full-text search across conversations and messages, and local Markdown/JSON export via Storage Access Framework.
- **Optimization & Diagnostics Dashboard:**
  - Battery, Battery Saver, and thermal throttling (`<= 2` threads under low battery `<= 15%` unplugged, OS Battery Saver, or `SEVERE+` thermal state).
  - Automatic idle runtime unload and transient cache trimming via `onTrimMemory`.
  - Quick fixed-prompt benchmark runner tracking tokens/sec and time-to-first-token (TTFT against `< 5000 ms` target) with Room-backed leaderboard history.
  - Live app memory footprint vs. `150 MB` idle target and one-tap redacted diagnostic bundle copy.

---

## Architecture & Module Layout

Cairn follows Clean Architecture + unidirectional data flow (`UiState` / `UiEvent` / `UiEffect`) with strict Gradle module boundaries:

| Module Group | Responsibility | Boundary Rules |
| --- | --- | --- |
| `:app` | Application entry point, `CairnNavHost` (`@Serializable` type-safe routes), Hilt wiring, crash/trim hooks | Wires `:data:*`, `:inference:*`, and `:feature:*` |
| `:domain` | Pure Kotlin domain entities, compatibility & calibration engines, chat tree resolver, repository interfaces, use cases | **Zero** Android framework dependencies |
| `:core:*` | `common`, `ui` (Material 3 theme + bundled Sora/Inter/JetBrains Mono fonts), `database` (Room + FTS4, exported v1–v4 schemas), `datastore`, `device` (RAM/CPU/battery/thermal telemetry), `network` (`OkHttpHubApi` + connectivity monitor), `storage` (Keystore secret storage, SAF importer, redacted crash store) | Network code confined strictly to `:core:network` |
| `:data:*` | `models`, `downloads`, and `chat` implementations of `:domain` repositories | Implements domain contracts; never imported by `:feature:*` |
| `:inference:api` | Engine-agnostic runtime contract (`load`, `generate`, `stop`, `unload`, `stats`), GGUF header parser | Zero network imports |
| `:inference:llamacpp` | Native C++/CMake JNI wrapper (`cairn_llama_jni.cpp`) targeting `llama.cpp` | Zero network imports (`LLAMA_CURL=OFF`, `LLAMA_OPENSSL=OFF`) |
| `:inference:service` | `InferenceProcessService` running in `:inference` with AIDL IPC and `onTrimMemory` idle unload | Only service layer referencing engines via registry |
| `:feature:*` | `onboarding`, `home`, `explore`, `model-details`, `downloads`, `library`, `chat`, `settings` (including `DiagnosticsScreen` & `AboutScreen`) | Depends only on `:domain` and `:core:ui` |
| `:build-logic` | Gradle convention plugins (`android`, `compose`, `hilt`, `ktlint`, `detekt`) | Shared build standardization |

---

## Tech Stack

- **Language & Build:** Kotlin `2.4.21`, Android Gradle Plugin `9.1.1`, Gradle Version Catalog (`gradle/libs.versions.toml`)
- **UI & Design:** Jetpack Compose, Material 3 (Basalt `#14161A` dark surface default, Ember `#E8743B` primary, Lichen `#5FB08A` offline-ready), adaptive `NavigationBar` / `NavigationRail`, bundled typography (`Sora`, `Inter`, `JetBrains Mono`)
- **State, DI & Concurrency:** ViewModel + `StateFlow`, Hilt `2.60.1`, Kotlin Coroutines & Flow, WorkManager `2.10.1`
- **Persistence & Security:** Room `2.7.0` (with FTS4 indices and tested non-destructive migrations v1 → v4), Jetpack DataStore `1.1.7`, Android Keystore AES-256-GCM
- **Networking & Serialization:** OkHttp `4.10.0`, `kotlinx.serialization` `1.10.0`
- **Native Runtime:** Android NDK + CMake `3.22.1`, `minSdk 28`, `targetSdk 36`, `arm64-v8a`

---

## Getting Started

### Prerequisites

- **JDK 17+** (Gradle JVM configured in `gradle.properties`)
- **Android SDK 36** & **Android NDK + CMake 3.22.1**
- **Gradle Wrapper** (`./gradlew`)

### 1. Vendor `llama.cpp` (Required for Physical ARM64 Inference)

By default, `:inference:llamacpp` builds a bounds-checked GGUF header validator and JNI shell (`CAIRN_HAS_LLAMA_CPP=0`) so all Kotlin, native CMake, and test suites compile cleanly out of the box.

To enable full local LLM execution on `arm64-v8a` devices, vendor the pinned `llama.cpp` commit (`b5120`) before building:

```bash
git clone --depth 1 --branch b5120 https://github.com/ggml-org/llama.cpp.git \
  inference/llamacpp/src/main/cpp/third_party/llama.cpp
```

CMake automatically detects `third_party/llama.cpp` and compiles with `-DGGML_NATIVE=OFF`, `-DGGML_OPENMP=OFF`, `-DGGML_LLAMAFILE=OFF`, `-DLLAMA_CURL=OFF`, and `-DLLAMA_OPENSSL=OFF` (see [`docs/NATIVE_VERSIONS.md`](docs/NATIVE_VERSIONS.md)).

### 2. Build the APK & Native Library

```bash
# Build native JNI library
./gradlew :inference:llamacpp:externalNativeBuildDebug

# Build debug APK
./gradlew :app:assembleDebug
```

Debug APK output is written to `app/build/outputs/apk/debug/`.

---

## Verification & Quality Checks

### Static Analysis & Lint

```bash
./gradlew ktlintCheck detekt
./gradlew lintDebug
```

### Unit & Robolectric Tests

Run suites module-by-module or in targeted debug batches:

```bash
# Pure JVM domain & inference contracts (matrix calibration, preflight, chat tree, compatibility)
./gradlew :domain:test :inference:api:test

# Core & data layers (Room migrations, FTS4, MockWebServer HF contracts, download resume, crash sanitization)
./gradlew :core:common:testDebugUnitTest :core:database:testDebugUnitTest \
  :core:datastore:testDebugUnitTest :core:device:testDebugUnitTest \
  :core:network:testDebugUnitTest :core:storage:testDebugUnitTest \
  :data:models:testDebugUnitTest :data:downloads:testDebugUnitTest :data:chat:testDebugUnitTest

# Inference isolation & UI Robolectric suites
./gradlew :inference:llamacpp:testDebugUnitTest :inference:service:testDebugUnitTest \
  :app:testDebugUnitTest
```

---

## Documentation

- [`docs/DEVICE_MATRIX.md`](docs/DEVICE_MATRIX.md) — Reference hardware tiers, calibrated RAM/KV ratio bands, and performance/memory targets
- [`docs/NATIVE_VERSIONS.md`](docs/NATIVE_VERSIONS.md) — Pinned `llama.cpp` version and mandatory offline CMake flags
- [`docs/VERIFIED.md`](docs/VERIFIED.md) — Phase-by-phase verification ledger separating tested guarantees from physical-device checks
- [`docs/adr/`](docs/adr/) — Architecture Decision Records (including Room `@Fts4` adoption on Android SQLite)

---

## Security & Privacy Notes

- Never commit `.gguf` model weights, Hugging Face tokens, `.env` secrets, or release keystores.
- Community GGUF weights downloaded from Hugging Face or imported locally remain governed by each upstream model repository's license.
