plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

android {
    namespace = "com.cairn.inference.service"

    buildFeatures {
        aidl = true
    }
}

dependencies {
    api(projects.inference.api)
    implementation(projects.inference.llamacpp)
    implementation(projects.core.common)
    implementation(projects.domain)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
}
