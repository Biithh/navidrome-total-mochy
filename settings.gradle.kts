@file:Suppress("UnstableApiUsage")

pluginManagement {
    repositories {
        google()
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

rootProject.name = "navidrome-total"

// Mochy's own module SDK (GPL-3.0, github.com/realidkroo/Mochy-Music), copied into sdk/
include(":sdk:mochy-api")
include(":sdk:mochy-bridge")
include(":sdk:mochy-pack")

// the Navidrome module itself (plain Kotlin, unit-tested on the computer)
include(":module")
// the Android wrapper that turns the module into the APK a .mochypck carries
include(":app")
