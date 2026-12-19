# ADR 0001: Phase 1 Foundation Decisions

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

Phase 1 sets up Cairn's multi-module Android codebase on AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21, including Room FTS5, Hilt DI, static analysis (`ktlint` + `detekt`), and the `llama.cpp` native JNI spike.

## Decisions

1. **Room FTS5 via `RoomDatabase.Callback` triggers + `@RawQuery`**
   - Room 2.7.0 exposes `@Fts3` and `@Fts4` annotations, not `@Fts5`.
   - To honor PRD Section 19's explicit FTS5 requirement for `message.content` and `conversation.title`, `CairnFts5Support` creates `conversation_fts` and `message_fts` virtual tables (`USING fts5`) and `AFTER INSERT/UPDATE/DELETE` synchronization triggers in `CairnDatabaseCallback.onCreate`, queried through sanitized `@RawQuery` DAO methods.
   - Schema JSON for all 9 Room tables is exported to `core/database/schemas/` via KSP (`room.schemaLocation`).

2. **ABI filtering: `arm64-v8a` in release, `arm64-v8a` + `x86_64` in debug**
   - PRD specifies `arm64-v8a` only for MVP production builds.
   - `app/build.gradle.kts` restricts `release` builds to `arm64-v8a`, while `inference:llamacpp` builds both `arm64-v8a` and `x86_64` in debug so local emulators can install the debug APK without `INSTALL_FAILED_NO_MATCHING_ABIS`.

3. **Graceful `llama.cpp` CMake detection without fake inference output**
   - `inference/llamacpp/src/main/cpp/CMakeLists.txt` compiles and links vendored `third_party/llama.cpp` when present (`CAIRN_HAS_LLAMA_CPP=1`).
   - When `third_party/llama.cpp` is not yet vendored, `libcairn_llama.so` still compiles the bounds-checked GGUF v2/v3 header parser and JNI bridge (`CAIRN_HAS_LLAMA_CPP=0`), returning a typed `AppError.EngineCrash` explaining how to vendor `llama.cpp` rather than ever faking generated tokens.

4. **Preserve `:app` namespace `com.example` with unique `applicationId`**
   - `:app` keeps `namespace = "com.example"` for container template compatibility while setting `applicationId = "com.aistudio.cairn.kqvxzm"`. All new library and feature modules use `com.cairn.*` namespaces.

## Consequences

- FTS5 triggers must be preserved and verified in every future Room migration test (Phase 2+).
- Before Phase 4 soak testing, vendor the pinned `llama.cpp` commit recorded in `docs/NATIVE_VERSIONS.md` and run physical `arm64-v8a` instrumented verification.
