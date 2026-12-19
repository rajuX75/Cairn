plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

android {
    namespace = "com.cairn.inference.llamacpp"
}

dependencies {
    api(projects.inference.api)
    implementation(projects.core.common)
    implementation(projects.domain)
}
