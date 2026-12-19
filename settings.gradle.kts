pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "Cairn"

include(":app")
include(":core:common")
include(":core:database")
include(":core:datastore")
include(":core:device")
include(":core:network")
include(":core:storage")
include(":core:ui")
include(":domain")
include(":data:chat")
include(":data:downloads")
include(":data:models")
include(":inference:api")
include(":inference:llamacpp")
include(":inference:service")
include(":feature:chat")
include(":feature:downloads")
include(":feature:explore")
include(":feature:home")
include(":feature:library")
include(":feature:model-details")
include(":feature:onboarding")
include(":feature:settings")
