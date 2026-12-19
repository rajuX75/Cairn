# Native Versions & Reproducible Build Pins

## llama.cpp

- **Repository:** `https://github.com/ggml-org/llama.cpp`
- **Pinned tag:** `b5120`
- **Pinned commit SHA:** `e8a62631b3b05bcf2ad0e0c686881a9f3e3f03ca`
- **Vendor path:** `inference/llamacpp/src/main/cpp/third_party/llama.cpp` (vendored without inner `.git/`)
- **Build status:** Vendored and compiled cleanly into `libcairn_llama.so` (`CAIRN_HAS_LLAMA_CPP=1`) for both `arm64-v8a` and `x86_64` via CMake 3.22.1.

### Re-vendoring command

```bash
git clone --depth 1 --branch b5120 https://github.com/ggml-org/llama.cpp.git \
  inference/llamacpp/src/main/cpp/third_party/llama.cpp
rm -rf inference/llamacpp/src/main/cpp/third_party/llama.cpp/.git
./gradlew :inference:llamacpp:externalNativeBuildDebug
```

### Mandatory CMake Flags (Android arm64-v8a / x86_64)

- `-DGGML_NATIVE=OFF` (prevents host `-march=native` cross-compilation breakage)
- `-DGGML_OPENMP=OFF` (avoids missing OpenMP runtime in standard Android NDK)
- `-DGGML_LLAMAFILE=OFF`
- `-DGGML_BACKEND_DL=OFF` (static CPU backend only)
- `-DGGML_CPU_ALL_VARIANTS=OFF`
- `-DGGML_CUDA=OFF`, `-DGGML_METAL=OFF`, `-DGGML_VULKAN=OFF`, `-DGGML_SYCL=OFF`, `-DGGML_HIP=OFF`, `-DGGML_RPC=OFF`
- `-DLLAMA_CURL=OFF` (enforces zero network code paths in `:inference:*`)
- `-DLLAMA_OPENSSL=OFF` (enforces zero TLS/socket code paths in `:inference:*`)
- `-DLLAMA_BUILD_TESTS=OFF`, `-DLLAMA_BUILD_EXAMPLES=OFF`, `-DLLAMA_BUILD_SERVER=OFF`, `-DLLAMA_BUILD_COMMON=OFF`, `-DLLAMA_BUILD_TOOLS=OFF`
- `-DBUILD_SHARED_LIBS=OFF` (links `llama`, `ggml`, `ggml-cpu` statically into `libcairn_llama.so`)
