plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

android {
    namespace = "com.cairn.inference.service"
}

dependencies {
    api(projects.inference.api)
    implementation(projects.inference.llamacpp)
    implementation(projects.core.common)
    implementation(projects.domain)
}
