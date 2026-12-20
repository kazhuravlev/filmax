plugins {
    id("filmax.kmp.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    val koinBom = project.dependencies.platform(libs.koin.bom)
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:network"))
            implementation(project(":core:domain"))

            implementation(koinBom)
            implementation(libs.koin.core)
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
            implementation(libs.ktor.client.mock)
        }
    }
}
