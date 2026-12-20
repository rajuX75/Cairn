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
include(":core:ui")
include(":core:database")
include(":core:datastore")
include(":core:device")
include(":core:network")
include(":core:storage")
include(":domain")
include(":data:models")
include(":data:downloads")
include(":data:chat")
include(":inference:api")
include(":inference:llamacpp")
include(":inference:service")
include(":feature:onboarding")
include(":feature:home")
include(":feature:explore")
include(":feature:model-details")
include(":feature:downloads")
include(":feature:library")
include(":feature:chat")
include(":feature:settings")
