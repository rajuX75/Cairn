plugins {
    alias(libs.plugins.cairn.android.library)
    alias(libs.plugins.cairn.android.hilt)
}

android {
    namespace = "com.cairn.core.datastore"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.domain)
    implementation(libs.androidx.datastore.preferences)
}
