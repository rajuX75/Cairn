# Cairn: Product Requirements Document

*Version 1.0 | December 15, 2026 | Offline-first AI model marketplace and chat runtime for Android*

## 1. Executive Summary

Cairn lets people discover open-source language models on Hugging Face, download them to an Android phone, and chat with them entirely on-device. After the one-time download, no network is required. The product combines three things: a curated model marketplace, a polished chat client, and a reliable local inference runtime.

**Name:** Cairn. A cairn is a hand-stacked stone marker that travels with you and needs no infrastructure. It suits an AI that you carry and own. *Action item: run trademark and Play Store name checks before launch.*

**Tagline:** Your AI. Your device. No cloud required.

**Primary engine:** llama.cpp (GGUF) via JNI. A secondary adapter for MediaPipe/LiteRT LLM formats is designed in but is not MVP.

**Guiding rule:** a reliable local chat experience beats a long feature list. No feature may silently fall back to remote inference.

## 2. Product Vision

Every capable phone becomes a private AI workstation. Users own their models, conversations and data.

## 3. Product Mission

Make running open models on a phone as easy as installing an app, and honest about what each phone can actually run.

## 4. Problem Statement

- Running local models today means sideloading GGUF files, guessing quantizations, and hitting out-of-memory crashes.
- Hugging Face hosts a huge number of models, but most are not runnable on Android, and nothing tells users which ones are.
- Cloud assistants require accounts, send prompts to servers, and fail offline.

## 5. Proposed Solution

1. A model explorer backed by the Hugging Face Hub API, filtered to formats Cairn can run.
2. A compatibility engine that scores every model file against the actual device (RAM, KV cache, storage, CPU features).
3. A resumable, verified download manager built for multi-gigabyte files.
4. A native inference runtime with streaming, cancellation and memory-safe loading.
5. A chat client with local persistence, Markdown, code highlighting and per-model settings.

## 6. Target Audience and Personas

- **Privacy-first professional (Amara, 34, lawyer):** wants to summarize sensitive documents without cloud exposure. Needs trust and simplicity.
- **Curious tinkerer (Dev, 22, CS student):** wants to try many models, compare speeds, and tweak sampling. Needs depth and benchmarks.
- **Connectivity-limited user (Rahim, 41, field researcher):** works with unreliable internet. Needs offline reliability and resumable downloads.
- **Android developer (Lina, 29):** wants a reference runtime and import-from-file. Needs transparency about engine and settings.

## 7. User Stories (selected)

- As a user, I can search for a model and immediately see whether it will run well on my phone.
- As a user, I can pause a 4 GB download on mobile data and resume it on Wi-Fi without losing progress.
- As a user, I can switch models mid-conversation history without losing earlier chats.
- As a user, I can use the app in airplane mode, including opening past chats and generating new replies.
- As a user, I can stop generation instantly and regenerate or edit a prompt.
- As a user, I can add a Hugging Face token to access gated models, stored securely.
- As a tinkerer, I can import a GGUF file from storage and see its metadata.

## 8. Product Goals

- First chat within 5 minutes of install on a recommended device (excluding download time).
- Zero silent network use during inference. Verified by network-isolation tests.
- Crash-free sessions above 99.5% at MVP launch, with out-of-memory kills handled gracefully.
- Compatibility labels that match real-world outcomes at least 90% of the time on a reference device matrix.

## 9. Non-Goals (MVP)

- Remote or cloud inference of any kind.
- Training or fine-tuning on device.
- Image, audio or multimodal models (roadmap only).
- iOS or desktop clients.
- User accounts, social features, or a hosted model catalog.
- Promising compatibility with all Hugging Face models.

## 10. Verified Facts and Assumptions

**Treated as established (confirm during Phase 1 spikes):**

- Hugging Face exposes public REST endpoints for model search and listing (`/api/models`), model detail, and a file tree with sizes and LFS hashes. File download is via `/{repo}/resolve/{revision}/{path}`, which redirects to a CDN and supports HTTP Range requests.
- Gated repositories require a user access token and prior acceptance of terms on the website.
- llama.cpp supports GGUF, ARM64 CPU inference with NEON and dot-product paths, and memory-mapped loading.

**Assumptions requiring prototype validation:**

- GPU backends (Vulkan/OpenCL) in llama.cpp on Android are device-dependent and may be slower or less stable than CPU. Treat as experimental, off by default.
- Hub API metadata for GGUF (architecture, context length) is not present for every repo. A fallback parser reads the GGUF header via a ranged request.
- Android 15 caps `dataSync` foreground services at roughly 6 hours per day. The download manager must handle the timeout callback and resume.
- Google's on-device LLM runtime and file formats (.task / LiteRT) have been changing. Confirm current packaging before building the second adapter.
- Real tokens-per-second figures vary widely by SoC. No speed is promised in marketing until benchmarked.

## 11. Functional Requirements

**FR-1 Device analysis:** detect Android version, total and available RAM, free storage, ABI, CPU features (NEON, dotprod, i8mm where readable), and available GPU/NNAPI backends. Cache results; re-run on demand.

**FR-2 Model explorer:** search by name, author or task; filter by format (MVP: GGUF), quantization, parameter range, license and compatibility; sort by downloads, likes, trending and recently updated. Pagination via cursor. Results cached in Room for offline browsing of previously seen metadata.

**FR-3 Model details:** model card rendered as Markdown (sanitized), license, gating status, architecture, parameter count, context length, file list with per-file size, quantization and compatibility label, and a recommended variant for this device.

**FR-4 Downloads:** queue, pause, resume, cancel, retry with backoff, speed and ETA display, SHA-256 verification against LFS metadata, duplicate prevention, storage pre-checks, Wi-Fi-only option, multi-file models (split GGUF shards).

**FR-5 Library:** list installed models, set active/default, load/unload, delete, verify integrity, re-download, import a local GGUF via the Storage Access Framework, view storage use.

**FR-6 Inference:** load model with memory-aware parameters, stream tokens, stop generation, apply the model's chat template, manage context window, report tokens per second, unload on low memory or on request.

**FR-7 Chat:** streaming Markdown, code highlighting, copy, regenerate, stop, edit prompt, delete message, rename, search, export (Markdown/JSON), system prompts, sampling settings, context controls, branching on edit/regenerate.

**FR-8 Offline:** every feature except discovery, download, update checks and token validation works with no network. Network-dependent UI is labeled and disabled gracefully.

**FR-9 Settings and privacy:** theme, storage location, Wi-Fi-only, token management, telemetry opt-in (off by default), data export and wipe.

## 12. Non-Functional Requirements

- **Performance:** cold start under 2 s to Home; chat UI at 60 fps while streaming; first token under 5 s for a loaded 1-3B model on a reference mid-range device (target, to be validated).
- **Reliability:** downloads survive process death and network changes; database migrations tested.
- **Memory:** inference runs in a dedicated process so a native out-of-memory kill never takes down the UI or chat history.
- **Battery and thermal:** observe thermal status and warn or throttle; foreground notification during generation if backgrounded.
- **Compatibility:** minSdk 28, arm64-v8a only at MVP, targetSdk current Play requirement.
- **Security:** see section 25.
- **Localization:** string resources externalized from day one; RTL-safe layouts.

## 13. Detailed Feature Specifications

### 13.1 Compatibility Engine

For each candidate file, estimate required memory:

`required = weights_resident + kv_cache + compute_buffers + runtime_overhead`

- `weights_resident`: file size if mmap is used (pages may be evicted under pressure), but plan against full size for a safe rating.
- `kv_cache = 2 x n_layers x context_length x n_kv_heads x head_dim x bytes_per_element` (f16 by default). When architecture details are missing, use a conservative per-parameter heuristic and label the estimate as approximate.
- `runtime_overhead`: fixed margin (start at about 10-15% plus a constant, tune empirically).

Compare against available RAM (not total) with an Android safety margin, free storage, and ABI/CPU feature support. Output one of:

- **Excellent:** needs under 45% of available RAM.
- **Good:** 45-65%.
- **Limited:** 65-80%. Warn about slowdowns, reduced context suggested.
- **Not recommended:** above 80%. Allow with explicit confirmation.
- **Unsupported:** wrong format/architecture, unsupported quantization, insufficient storage, or ABI mismatch.
- **Experimental** badge: architecture present in the file but not yet in the validated list.

Thresholds are starting values, to be calibrated against the device matrix in Phase 7.

### 13.2 File Selection

The app never downloads a whole repository. For each repo it lists the file tree, keeps `.gguf` files, groups split shards (`-00001-of-0000N`), reads quantization from the file name or GGUF header, excludes unrelated assets, and lets the user pick one variant. Default recommendation: the highest-quality quantization rated Good or better for the device (typically Q4\_K\_M class on 6-8 GB devices).

### 13.3 Chat Branching

Messages form a tree (`parent_id`). Editing a prompt or regenerating creates a sibling branch; the UI shows a branch switcher. The active path is stored per conversation.

### 13.4 Model Switching

Conversations store messages independent of the model. Each assistant message records the model that produced it. On switching, the new model re-ingests the visible path through its own chat template; a context-fit indicator warns if history exceeds the window and offers truncation or summarization (summarization is post-MVP).

## 14. User Journeys

1. **First run:** Splash, onboarding (3 screens: private, offline, yours), device analysis, Home with a recommended starter model, one-tap download, loading screen, first chat.
2. **Discover and download:** Explorer, search, details, choose variant, download with notification, completes and verifies, Set active.
3. **Daily chat (offline):** open app in airplane mode, Home shows the offline indicator, resume conversation, model auto-loads, generate.
4. **Failure recovery:** model load fails from low memory, app explains, suggests a smaller quantization or lower context, and offers one-tap retry.

## 15. Information Architecture and Navigation

Bottom navigation with four destinations: **Home, Explore, Library, Chats**. Settings from the Home top bar. The chat screen is full-screen and reached from Home, Library or Chats. A persistent mini-status chip shows the active model and load state.

Navigation graph: Splash, Onboarding, DeviceAnalysis, Home. Home links to Explore (Search Results, Model Details), Library (Model Settings, Storage), Chats (Chat, Chat Settings), Downloads, and Settings (Storage, About and Licenses).

## 16. Screen Specifications

Each screen defines empty, loading and error states. Layouts are single-column phone-first with adaptive two-pane on tablets and foldables (list/detail).

| Screen | Key components | Empty / loading / error |
| --- | --- | --- |
| 1 Splash | Cairn mark animates into place | none |
| 2 Onboarding | 3 pages, skip, privacy summary | n/a |
| 3 Device analysis | RAM, storage, CPU, backends, capability tier card | Spinner; partial results if a probe fails |
| 4 Home | Welcome, active model card, Start chat, recents, downloads, storage bar, recommendations, offline chip | Empty: starter-model CTA; offline: hides recommendations |
| 5 Explorer | Search bar, filter chips, sort menu, result cards with size and compatibility badge | Skeleton list; offline shows cached results with banner |
| 6 Search results | Same cards, infinite scroll | No results with tips; retry on error |
| 7 Model details | Header, badges, recommended variant, file list, model card tab, license block | Gated: token prompt; rate limit: retry later |
| 8 Download manager | Active, queued, completed; speed, ETA, pause/cancel | Empty illustration; per-item error with Retry |
| 9 Library | Installed models, active marker, size, verify, delete | Empty: go to Explore |
| 10 Model loading | Progress, memory estimate, cancel | Failure card with fix suggestions |
| 11 Chat | Message list, composer, stop button, model chip, tokens/s | Empty: starter prompts; error bubble with retry |
| 12 Conversation history | Search, rename, delete, export | Empty state; search no-results |
| 13 Chat settings | System prompt, temperature, top-p, top-k, repeat penalty, max tokens, context length | Reset to defaults |
| 14 Model settings | Threads, GPU layers (experimental), mmap, KV cache type, context default | Warnings on risky values |
| 15 Storage | Per-model sizes, cache, orphaned partial files, clean-up | Nothing to clean |
| 16 App settings | Theme, Wi-Fi-only, token, telemetry, backup, wipe | n/a |
| 17 About and licenses | Version, open-source licenses, model attributions | n/a |

## 17. Brand and Design System

- **Personality:** calm, sturdy, quietly confident. Less neon-AI, more instrument.
- **Logo:** three stacked rounded stones, the top one slightly offset; the mark doubles as a loading indicator. App icon: ember-orange top stone on a basalt background.
- **Colors (dark default):** Basalt `#14161A` background, Granite `#1E2228` surface, Mist `#E6E8EB` text, **Ember** `#E8743B` primary, Lichen `#5FB08A` for offline/ready states, Amber warning `#E0B04A`, Error `#E5604D`.
- **Colors (light):** Chalk `#F6F4F0` background, Sand `#ECE8E1` surface, Ink `#1A1C20` text, Ember `#C95A24` primary, Lichen `#2F7D58`.
- **Typography:** Sora for headings, Inter for body, JetBrains Mono for code (all open licenses).
- **Shape and motion:** 16 dp card radius, soft tonal elevation, 200-300 ms standard easing, reduced-motion respected.
- **Material 3:** custom color scheme and typography, dynamic color optional (off by default to protect brand).
- **Iconography:** rounded outline icons; illustrations are monochrome stone motifs.

## 18. Technical Architecture

**Stack:** Kotlin, Jetpack Compose, Material 3, Coroutines/Flow, Hilt, Room, DataStore, WorkManager, OkHttp, kotlinx.serialization, NDK/CMake with JNI to llama.cpp.

**Pattern:** clean architecture with unidirectional data flow (ViewModel exposes immutable UiState; UI sends Intents/Events).

**Modules:**

- `app`: entry point, navigation host, DI wiring.
- `core:common`, `core:ui` (design system), `core:network`, `core:database`, `core:datastore`, `core:storage`, `core:device`.
- `domain`: entities, repository interfaces, use cases (pure Kotlin).
- `data:models` (Hugging Face, catalog cache), `data:downloads`, `data:chat`.
- `inference:api` (engine interface), `inference:llamacpp` (JNI and native), `inference:service` (isolated process and binder).
- `feature:home`, `feature:explore`, `feature:model-details`, `feature:downloads`, `feature:library`, `feature:chat`, `feature:settings`, `feature:onboarding`.

Feature modules depend on `domain` and `core:ui`, never on each other; navigation is via route contracts in `app`.

**Engine interface (sketch):**

`InferenceEngine { load(modelPath, params): Flow<LoadState>; generate(request): Flow<TokenEvent>; stop(); unload(); stats(): EngineStats }`

`TokenEvent` = Token(text), Done(stats), Error(cause). Engines register by format, so a MediaPipe/LiteRT adapter later requires no changes outside `inference:*` and a registry entry.

**Inference process isolation:** the engine runs in a separate `:inference` process bound by a service. If the system kills it for memory, the app survives, shows a recoverable error, and the draft message and history are intact.

**Engine decision:** llama.cpp is primary because GGUF is the dominant community format on Hugging Face, supports a wide range of quantizations and architectures, has an active ARM-optimized CPU path, and has permissive licensing. MLC and ONNX Runtime require model-specific compilation or conversion, which conflicts with direct download of arbitrary repos. MediaPipe/LiteRT is the planned second adapter for Google-format models.

## 19. Data Model and Database Schema (Room)

- `model(id PK, repo_id, author, name, license, gated, pipeline_tag, architecture, param_count, context_length, last_synced)`
- `model_file(id PK, model_id FK, revision, path, size_bytes, sha256, quantization, shard_index, shard_count, format, compat_label)`
- `installed_model(id PK, model_id FK, file_group_id, local_path, installed_at, verified_at, status, is_default)`
- `download(id PK, model_file_id FK, state, bytes_downloaded, bytes_total, etag, temp_path, error_code, created_at, updated_at)`
- `conversation(id PK, title, created_at, updated_at, system_prompt, settings_json, active_leaf_id)`
- `message(id PK, conversation_id FK, parent_id, role, content, model_id, created_at, token_count, gen_stats_json)`
- `prompt_preset(id PK, name, text)`
- `benchmark_result(id PK, installed_model_id FK, device_fingerprint, tokens_per_sec, ttft_ms, context_len, created_at)`
- `device_profile(id PK, json, captured_at)`
- Full-text search (FTS5) over `message.content` and `conversation.title`.

Conversation encryption (optional, v1.1) uses SQLCipher with a key wrapped by Android Keystore.

## 20. Hugging Face Integration Strategy

- **Search/listing:** `GET /api/models` with `search`, `filter=gguf`, `sort`, `direction`, `limit`. Expand fields as needed for tags, downloads, likes, license, gated status.
- **Details:** model info endpoint plus the repo README for the model card.
- **Files:** tree endpoint on the chosen revision (recursive) returns path, size and LFS object id (SHA-256). Pin downloads to a commit SHA, not a moving branch.
- **Download:** `GET /{repo}/resolve/{sha}/{path}` with Range headers. Follow redirects; **do not forward the Authorization header to the CDN host** after redirect. Large files are served through LFS/Xet backends transparently by the resolve endpoint.
- **Auth:** optional user token, encrypted with Android Keystore-backed storage, redacted from all logs, validated via a whoami call, revocable in Settings.
- **Gated and private repos:** detect 401/403, explain, deep-link to the model page to accept terms, then retry with token.
- **Rate limits:** respect 429 and Retry-After, cache responses with ETag, debounce search input.
- **Untrusted metadata:** all strings from the Hub are treated as hostile. Sanitize Markdown (no raw HTML or remote images by default), cap lengths, validate file paths (reject `..`, absolute paths, odd characters) before writing to disk.
- **License respect:** show license and restrictions before download; require acknowledgement for non-permissive or custom licenses; display attribution in About.

## 21. Model Download Lifecycle

States: `Queued, Preparing, Downloading, Paused, Verifying, Completed, Failed, Cancelled`.

1. Preflight: free space at least 1.1x size, network policy, duplicate check (same repo, revision, file).
2. Create temp `.part` file in app-specific storage; record ETag and size.
3. Download via OkHttp with Range from the last confirmed byte; flush periodically; persist progress.
4. Foreground service/WorkManager keeps the transfer alive; handle Android 15 `dataSync` timeout by saving state and rescheduling.
5. On interruption, exponential backoff with jitter; auto-resume on connectivity.
6. Verify SHA-256 against LFS hash; mismatch deletes the part and marks Failed (Corrupt).
7. Atomic rename into `models/` and write `installed_model`.
8. Multi-file models download as a group; the model is installable only when all shards verify.

If the server does not honor Range, restart cleanly and tell the user resume is unavailable.

## 22. Local Inference Lifecycle

`Idle, Loading, Ready, Generating, Stopping, Unloading, Error`.

- **Load:** pick parameters from the compatibility profile (context length, threads = performance cores, mmap on, KV cache type). Pre-check available memory; abort with guidance rather than risk a kill.
- **Generate:** apply chat template from GGUF metadata (fallback template picker), tokenize, stream tokens through a bounded channel, honor cancellation within one token step.
- **Context management:** track tokens used; when nearing the limit, warn and truncate oldest turns (keep system prompt). Reuse KV cache for shared prefixes.
- **Pressure handling:** respond to `onTrimMemory` and thermal status; unload idle models after a configurable timeout (default 10 minutes).
- **Lifecycle:** generation continues briefly in background under a foreground notification; the service releases native memory on unload and on process death.

## 23. Offline Functionality

All models, metadata snapshots, conversations and settings are local. The app declares INTERNET permission for discovery and downloads only; the inference process has no network code path and a CI test asserts no socket use during generation. Online-only controls show a cloud-off glyph and an explanatory sheet.

## 24. Device Compatibility Strategy

Tiered device profile (Entry under 6 GB RAM, Mid 6-8 GB, High 12 GB or more) drives onboarding recommendations (for example, 1-3B parameter models at Q4 on Entry/Mid, 7-8B on High). Tiers are heuristics, refined by benchmark data stored locally and, only if the user opts in, shared anonymously.

## 25. Privacy and Security

**Stays on device:** prompts, responses, conversations, models, settings, benchmarks, tokens.

**Leaves the device (only when the user triggers it):** Hub search and metadata requests, model downloads, optional token validation, and opt-in crash/diagnostic reports.

- No account, no ads, no analytics by default.
- Token in Keystore-backed encrypted storage; never logged; excluded from backups.
- Model files stored in app-private storage; GGUF parser is bounds-checked and fuzz-tested; models loaded only after hash verification (imports show a warning that provenance is unverified).
- Certificate validation default; no cleartext HTTP.
- Secure delete: wipe conversations and remove files on request; backups are user-initiated, optionally passphrase-encrypted.
- Dependency scanning in CI; reproducible native build with pinned llama.cpp commit.

## 26. Error Handling

Typed error model (`NetworkError, RateLimited, Gated, InsufficientStorage, Corrupt, OutOfMemory, UnsupportedArchitecture, EngineCrash`). Each maps to a plain-language message, a cause, and a primary action (retry, smaller variant, free space, add token). Errors are never shown as raw exceptions.

## 27. Performance Requirements (targets, validate on devices)

- Explorer search results under 1.5 s on a good connection.
- Model load under 15 s for a 2-3 GB model on a mid-range device.
- UI jank under 1% frames during streaming.
- Download throughput limited by network, with CPU use under 10% during transfer.
- Idle memory (no model loaded) under 150 MB.

## 28. Accessibility

TalkBack labels on all controls; dynamic type up to 200%; minimum 48 dp touch targets; contrast WCAG AA in both themes; streaming text announced politely with a pause option; no information conveyed by color alone (compatibility badges include text); reduced-motion support.

## 29. Testing Strategy

- **Unit:** compatibility math, file grouping, state machines, template handling.
- **Integration:** Room migrations, download resume against a local mock server with Range support, checksum failure paths.
- **UI:** Compose tests for core flows; screenshot tests for light/dark and large font.
- **Native:** instrumented load/generate/stop tests with a tiny GGUF; fuzz the GGUF parser.
- **Device matrix:** at least 6 devices across tiers and 3 SoC vendors; soak tests for thermals.
- **Network isolation:** airplane-mode end-to-end run; socket-use assertion in inference process.
- **Security:** token redaction tests, path traversal tests, dependency audit.

## 30. MVP Scope

**In:** onboarding, device analysis, Home, GGUF-only explorer with search/sort/filters, model details with variant recommendation, download manager (pause/resume/verify), library with import, llama.cpp inference with streaming, chat with persistence, Markdown and code blocks, regenerate/stop/edit, system prompt and sampling settings, offline behavior, dark and light themes, HF token support.

**v1.1:** conversation branching UI, export, FTS search polish, benchmarking and tokens/s history, prompt library, favorites, encrypted storage, backup/restore.

**Future:** second engine adapter, model comparison, GPU acceleration if stable, update notifications, multimodal, optional end-to-end-encrypted sync.

## 31. Development Milestones

| Phase | Deliverables | Depends on | Done when |
| --- | --- | --- | --- |
| 1 Foundation | Project, modules, design system, navigation, Room, device detection, **inference spike** (llama.cpp running a tiny GGUF in JNI) | None | App launches, device profile shown, spike generates tokens |
| 2 Hub integration | Search, details, file grouping, compatibility engine | 1 | Search to details works with real data; labels verified on 3 devices |
| 3 Downloads | Service, resume, verification, storage manager | 2 | 4 GB download survives kill and network loss; hash verified |
| 4 Inference | Isolated service, load/unload, streaming, memory handling | 1, 3 | Stable 30-minute generation; OOM handled without UI crash |
| 5 Chat | UI, persistence, settings, model switching | 4 | Full conversation flow, edit/regenerate/stop |
| 6 Offline | Cached metadata, offline states, isolation tests | 5 | Full journey passes in airplane mode |
| 7 Optimization | Benchmarks, battery, memory, crash handling, calibrate thresholds | 4-6 | Targets in section 27 met on matrix |
| 8 Release | Security review, docs, Play listing, closed beta | 7 | Beta feedback resolved; policy review passed |

## 32. Release Strategy

Internal alpha after Phase 5, closed beta (Play testing track, 200-500 users across device tiers) after Phase 7, staged production rollout at 5%, 20%, 50%, 100% gated on crash-free rate. Play listing positions Cairn as a client for user-chosen open models; models are downloaded by the user, not bundled. Review Play policy on generative AI and content safety before submission, and include a report/flag path and clear license display.

## 33. Monetization

- **Free forever:** discovery, downloads, local inference, chat, basic settings.
- **Cairn Pro (one-time purchase or low annual):** benchmarking suite and history, model comparison, encrypted vault and backups, prompt library sync across devices (optional, end-to-end encrypted), advanced inference presets, themes.
- No ads, no data sale, no paywalled inference. Competitive edge: honest compatibility scoring, resumable verified downloads, and a polished UX compared with command-line and hobby wrappers.

## 34. Risks and Mitigations

| Risk | Mitigation |
| --- | --- |
| OOM kills on low-RAM devices | Isolated process, conservative estimates, load pre-checks, smaller-variant suggestions |
| Hub API or Xet behavior changes | Thin API client behind an interface, contract tests, pinned-commit downloads |
| Slow or hot devices | Thread tuning, thermal monitoring, benchmark-based guidance |
| Native build and llama.cpp churn | Pin commit, CI native builds, upgrade on a schedule with regression suite |
| License and content-policy issues | License display and acknowledgement, report path, Play policy review early |
| Foreground-service limits | WorkManager plus timeout handling, resumable design |
| Overpromising compatibility | Calibrated labels, Experimental tier, published device matrix |

## 35. Acceptance Criteria (MVP)

1. Fresh install on a reference device reaches a first completed chat reply using a downloaded model, with no account.
2. Airplane-mode test: app launch, load model, new chat, continue old chat, and library actions all succeed.
3. A 3 GB download interrupted by process kill and network loss resumes and passes SHA-256 verification.
4. A model rated Unsupported cannot be loaded; Not recommended requires confirmation; Limited displays a warning.
5. Forcing an out-of-memory condition in the inference process leaves the UI responsive and the conversation intact.
6. Hugging Face token never appears in logs, backups or crash reports.
7. Stop halts token output within 500 ms.
8. All 17 required screens implement empty, loading and error states in light and dark themes and pass TalkBack and 200% font checks.
9. Compatibility labels match real outcomes on at least 90% of tested model-device pairs.
10. No socket activity in the inference process during generation (automated check).
