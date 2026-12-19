plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.cairn.data.chat"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.database)
    implementation(projects.domain)
    implementation(projects.inference.api)
    implementation(projects.inference.service)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.androidx.room.runtime)
    testImplementation(libs.androidx.room.ktx)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
}
