# Cairn Reference Device Matrix & Calibrated Thresholds

This matrix defines the reference Android device tiers, canonical GGUF test models, and Section 27 optimization targets used to calibrate `CompatibilityEvaluator`, `InferencePreflightChecker`, memory trim guards, and battery/thermal throttling.

## 1. Reference Device Tiers

| Reference Profile | SoC / Vendor | ABI | Total RAM | Typical Avail RAM | Free Storage | Hardware Features | Tier |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Entry 4GB (MediaTek) | Helio G99 (MediaTek) | `arm64-v8a` | 4.0 GiB | 2.1 GiB | 12.0 GiB | NEON only (no dotprod/i8mm) | `ENTRY` |
| Entry 4GB (Snapdragon) | Snapdragon 680 (Qualcomm) | `arm64-v8a` | 4.0 GiB | 2.2 GiB | 16.0 GiB | NEON + DotProd | `ENTRY` |
| Mid 6GB (Tensor) | Tensor G2 (Google) | `arm64-v8a` | 6.0 GiB | 4.2 GiB | 24.0 GiB | NEON + DotProd | `MID` |
| Mid 8GB (Snapdragon) | Snapdragon 7+ Gen 2 (Qualcomm) | `arm64-v8a` | 8.0 GiB | 5.0 GiB | 32.0 GiB | NEON + DotProd + FP16 | `MID` |
| High 12GB (Snapdragon) | Snapdragon 8 Gen 3 (Qualcomm) | `arm64-v8a` | 12.0 GiB | 7.5 GiB | 64.0 GiB | NEON + DotProd + I8MM + FP16 | `HIGH` |
| High 16GB (Snapdragon) | Snapdragon 8 Elite (Qualcomm) | `arm64-v8a` | 16.0 GiB | 10.5 GiB | 128.0 GiB | NEON + DotProd + I8MM + FP16 | `HIGH` |
| Legacy 32-bit Baseline | ARMv7 / x86 | `armeabi-v7a` | 4.0 GiB | 2.5 GiB | 16.0 GiB | No `arm64-v8a` | `ENTRY` (`UNSUPPORTED`) |

## 2. Calibrated Compatibility Thresholds

Cairn never claims a model "will run" — ratings remain hardware estimates:

- **Usable RAM Budget**: `min(totalRam * 0.58, totalRam - 1.25 GiB, availableRam * 0.85)`
  Reserves OS, SurfaceFlinger, and Android Low Memory Killer (LMK) headroom across 4 GB–16 GB devices.
- **Compatibility Ratio Bands** (`estimatedRam / usableRamBudget`):
  - `<= 0.60` → `EXCELLENT` (downgraded to `GOOD` if Android reports `lowMemory`)
  - `<= 0.82` → `GOOD`
  - `<= 0.96` → `LIMITED` (loads allowed with tight-memory advisory; suggests Q8_0 KV or smaller context)
  - `> 0.96` or insufficient storage (`size * 1.25 + shardAllowance`) → `NOT_RECOMMENDED` (requires confirmation before loading)
- **Matrix Agreement Target**: `>= 90%` label agreement across the calibrated reference device/model cases in `CompatibilityMatrixCalibrationTest`.

## 3. Section 27 Performance, Memory, Thermal, & Crash Targets

| Metric | Target | Enforcement Mechanism |
| --- | --- | --- |
| Cold launch to Home | `< 2.0 s` | Deferred heavyweight init; DataStore + Room queries on IO |
| Idle main-process RSS/PSS | `< 150 MB` | Live PSS/heap monitor in `DeviceDiagnosticsRepository`; `onTrimMemory` cache trimming |
| Warm load TTFT (`1K` ctx, mid-tier) | `< 5000 ms` | Measured in `RunBenchmarkUseCase` (`<= 5000 ms` target badge) |
| Generation stop latency | `< 500 ms` | Native cooperative token check + `:inference` stop signal |
| Sustained speed targets | `>= 5 tok/s` (Mid), `>= 12 tok/s` (High) | Thread & mmap tuning; verified in benchmark suite (physical speed telemetry on arm64 device) |
| Battery & thermal guard | Cap threads `<= 2` when battery `< 15%` (uncharged) or Power Saver ON; unload at `CRITICAL` thermal | `DeviceDiagnosticsRepository` + `InferencePreflightChecker` + `InferenceProcessService` |
| Private crash reporting | 100% local, zero tokens/network | `FileCrashLogRepository` + `CairnCrashSanitizer` (`hf_*` / `Bearer` / email scrubbed; 5 files max) |
