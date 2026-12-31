import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    // JVM target for desktop testing (optional)
    jvm()

    // Note: JS and WASM targets removed - not needed for mobile app
    // and incompatible with some dependencies

    sourceSets {
        all {
            languageSettings {
                // Enable experimental datetime APIs to suppress warnings
                optIn("kotlin.time.ExperimentalTime")
                optIn("kotlinx.datetime.ExperimentalDateTimeApi")
            }
        }

        commonMain.dependencies {
            // Kotlin Coroutines for Flow support
            implementation(libs.kotlinx.coroutinesCore)
            // DateTime for domain layer timestamp handling
            implementation(libs.kotlinx.datetime)
            // JSON reads for the Brain at Home wire (domain/brainlink). Runtime
            // only: parseToJsonElement needs no compiler plugin, and composeApp
            // already depends on this artifact at the same catalog version.
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
        }
    }
}

android {
    namespace = "app.m1k3.shared"
    compileSdk {
        version =
            release(
                libs.versions.android.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.android.compileSdkMinor
                        .get()
                        .toInt()
            }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    defaultConfig {
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
    }
}

// CrisisReplyMacParityTest reads two of the Mac's Swift files. Named as inputs, so a change to either one alone
// is not answered "up to date" from the last run or the build cache (#1045).
tasks.named<Test>("jvmTest") {
    inputs
        .files("../../macos/Sources/M1K3Chat/CrisisReply.swift", "../../macos/Sources/M1K3Chat/CrisisCues.swift")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
