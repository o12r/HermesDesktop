pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "HermesDesktop"

include(":desktop")

// Protocol layer shared with the Android app. Read-only reuse: nothing in HermesAndroid is edited.
include(":shared")
project(":shared").projectDir = file("../HermesAndroid/shared")
