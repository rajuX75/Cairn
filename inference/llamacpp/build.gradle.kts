import java.io.File

plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

val sdkRootDir: File? = (System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT"))
    ?.takeIf { it.isNotBlank() }
    ?.let(::File)
val targetNdkVersion = "27.2.12479018"
val targetCmakeVersion = "3.22.1"
val hasNativeToolchain: Boolean = sdkRootDir != null &&
    File(sdkRootDir, "ndk/$targetNdkVersion").isDirectory &&
    File(sdkRootDir, "cmake/$targetCmakeVersion").isDirectory

android {
    namespace = "com.cairn.inference.llamacpp"

    if (hasNativeToolchain) {
        ndkVersion = targetNdkVersion

        defaultConfig {
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DANDROID_STL=c++_shared")
                }
            }
        }

        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = targetCmakeVersion
            }
        }
    }
}

dependencies {
    api(projects.inference.api)
    implementation(projects.core.common)
    implementation(projects.domain)
}
