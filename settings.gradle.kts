pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // F-Droid style: no proprietary repos needed. Everything below is open source.
    }
}

rootProject.name = "Nizam"
include(":core", ":app")
