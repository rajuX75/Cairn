plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

android {
    namespace = "com.cairn.inference.llamacpp"

    defaultConfig {
        ndk {
            // MVP production target is arm64-v8a; x86_64 included for local emulator spike runs.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DGGML_BACKEND_DL=OFF",
                    "-DLLAMA_CURL=OFF",
                    "-DLLAMA_OPENSSL=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    api(projects.inference.api)
    implementation(projects.core.common)
    implementation(projects.domain)
}
