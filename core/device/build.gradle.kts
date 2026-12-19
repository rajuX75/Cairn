plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.cairn.core.device"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.database)
    implementation(projects.domain)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
}
