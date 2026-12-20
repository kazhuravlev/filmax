import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("filmax.detekt")
}

kotlin {
    android {
        // :core:network -> com.filmax.core.network
        namespace = "com.filmax" + project.path.replace(':', '.')
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        withHostTest {}
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()
    iosX64()
    tvosArm64()
    tvosSimulatorArm64()
}
