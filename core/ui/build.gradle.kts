plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.library.compose)
}

android {
    namespace = "com.cairn.core.ui"
}

dependencies {
    implementation(projects.domain)
    implementation(libs.androidx.core.ktx)
}
