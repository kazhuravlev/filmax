pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.library")                       version "9.5.3"
        id("com.android.application")                   version "9.5.3"
        id("org.jetbrains.kotlin.android")              version "2.5.0"
        id("org.jetbrains.kotlin.jvm")                  version "2.5.0"
        id("org.jetbrains.kotlin.plugin.compose")       version "2.5.0"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
