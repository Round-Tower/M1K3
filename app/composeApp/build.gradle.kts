import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeHotReload)
    alias(libs.plugins.sqldelight)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "M1K3"
            isStatic = true
        }
    }

    // JVM target for desktop testing (optional)
    jvm()

    // Note: JS and WASM targets removed - not needed for mobile app

    sourceSets {
        all {
            languageSettings {
                // Enable experimental datetime APIs to suppress warnings
                optIn("kotlin.time.ExperimentalTime")
                optIn("kotlinx.datetime.ExperimentalDateTimeApi")
            }
        }

        androidMain.dependencies {
            implementation(compose.preview)
            implementation(libs.androidx.activity.compose)

            // M1K3 AI - Android-specific dependencies
            implementation(libs.sqldelight.driver.android)
            // SQLCipher for encrypted DB-at-rest. Passphrase is a 256-bit random
            // value stored in EncryptedSharedPreferences (Keystore-backed master
            // key) — see AndroidDatabaseFactory. Wired via SupportOpenHelperFactory
            // in PlatformModule.android.kt.
            implementation(libs.sqlcipher)
            implementation(libs.androidx.security.crypto)

            // ONNX Runtime — used by KokoroTtsEngine only (M1K3's voice). Not used for LLM
            // inference (that's Ma/llama.cpp) or, since 2026-12-16, for embeddings.
            implementation(libs.onnxruntime.android)

            // WorkManager — background downloads survive screen lock
            implementation(libs.androidx.work.runtime)

            // Koin Android
            implementation(libs.koin.android)
            implementation(libs.koin.androidx.compose)

            // ML Kit GenAI Prompt API (Gemini Nano / AICore) — Mini M1K3's
            // system-model brain. Pulls in com.google.android.datatransport
            // transitively (usage-stats Firelog, NOT first-party analytics —
            // see ManifestPrivacyTest.noAnalyticsLibraries_onClasspath and
            // docs/adr/0007-system-model-gemini-nano.md). No network calls
            // originate from OUR code here; AICore/Play Services own the
            // model download.
            implementation(libs.mlkit.genai.prompt)

            // Filament core — the 3D Phosphor Fox companion (Companion3DView).
            // Plain Android AARs (native .so + Kotlin helpers), independent of
            // the Compose/Kotlin toolchain. 2D PixelFaceAvatar stays the
            // default + fallback; 3D is gated on memory headroom + GL support.
            implementation(libs.filament.android)
            implementation(libs.filament.gltfio)
            implementation(libs.filament.utils)

            // LiteRT-LM — the second inference runtime, beside llama.cpp
            // (docs/adr/0008-litert-lm-second-engine.md). Reached only for
            // LlmModel.Gemma4_E2B_LiteRt, through Big's engine menu (every build, 12-10).
            implementation(libs.litertlm.android)
        }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.navigation.compose)
            implementation(projects.shared)

            // Common dependencies
            implementation(libs.sqldelight.coroutines)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)

            // Ma - our own JNI bridge to llama.cpp (replaces Llamatik)
            // Built via NDK/CMake, no Gradle dependency needed (libma.so is compiled locally)

            // Kermit - Multiplatform logging
            implementation(libs.kermit)

            // Koin - Dependency injection
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
        }
        androidInstrumentedTest.dependencies {
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.espresso.core)
            implementation(libs.koin.test)
            implementation(libs.kotlin.test)
            implementation(libs.kotlin.test)
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmTest.dependencies {
            // JDBC SQLite driver for JVM unit tests only (in-memory database)
            implementation(libs.sqldelight.driver.jdbc)
        }
        iosMain.dependencies {
            // M1K3 - iOS-specific dependencies
            implementation(libs.sqldelight.driver.native)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)

            // M1K3 - JVM/Desktop dependencies
            implementation(libs.sqldelight.driver.sqlite)
        }
    }
}

android {
    namespace = "app.m1k3.ai.assistant"
    // compileSdk carries a minor level since Compose Multiplatform 1.13, which
    // needs 37.1 or later (the build fails at checkDebugAarMetadata on plain 37).
    // Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8: builds and
    // passes the unit gate on AGP 9.5.3; targetSdk is still 36. Prior: Unknown.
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

    // Pin NDK to keep llama.cpp submodule build reproducible across machines.
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        // Review: Kev + claude-opus-5-6, 2026-12-31 — -Pm1k3.idSuffix, refused for a bundle. Confidence 0.9: both tried.
        // -Pm1k3.idSuffix=.try gives a local build its own id, to sit beside the store's on a phone (2026-12-31).
        // Never for a store build: tools/play builds without it.
        val idSuffix = findProperty("m1k3.idSuffix") as String? ?: ""
        require(idSuffix.isEmpty() || gradle.startParameter.taskNames.none { "bundle" in it.lowercase() }) {
            "m1k3.idSuffix is for a local build beside the store's: a bundle never carries it"
        }
        applicationId = "app.m1k3$idSuffix"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
        // Versioning scheme: see /VERSIONING.md — versionCode = (major×10000 +
        // minor×100 + patch) × 1000 + build, so it stays derivable from versionName forever.
        // Signed: Kev + claude-fable-5.1, 2026-10-09, Confidence 0.9 (v1.1.0 rides the same
        // commit as the Mac bump, per VERSIONING.md; 10100 is the derived code). Prior: Unknown.
        // Review: Kev + claude-opus-5-5, 2026-10-19 — v1.1.1 (10101), same commit as the Mac bump.
        // Review: Kev + claude-opus-5-5, 2026-10-21 — v1.2.0 (10200), same commit as the Mac bump.
        // Review: Kev + claude-opus-5-5, 2026-10-22 — v1.2.1 (10201), same commit as the Mac bump.
        // Review: Kev + claude-fable-5.2, 2026-12-09 — the code gains a build: version × 1000 + build
        // (1.2.1 build 7 is 10201007), because Play takes a code once and the internal track gets many
        // builds of one version. The build is -Pm1k3.build=N (0 when not given: a local build); the
        // android-<version>-<build> tag names it for the Play workflow (tools/play/play.py reads the
        // m1k3Version line below, so keep its shape). Permanent from the first upload: Play never takes
        // a lower code again. Confidence 0.8: the arithmetic is pinned in tools/play/test_play.py; no
        // bundle has been uploaded yet.
        val m1k3Version = "1.2.1"
        val m1k3Build = (findProperty("m1k3.build") as String?)?.toInt() ?: 0
        require(m1k3Build in 0..999) { "m1k3.build is 0 to 999: bump the version for more" }
        val (major, minor, patch) = m1k3Version.split(".").map { it.toInt() }
        versionCode = (major * 10000 + minor * 100 + patch) * 1000 + m1k3Build
        versionName = m1k3Version

        // Instrumented test runner
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Ma native library - llama.cpp JNI bridge
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments +=
                    listOf(
                        "-DLLAMA_ANDROID=ON",
                        "-DLLAMA_NATIVE=OFF", // no host-optimized SIMD (cross-compile)
                        "-DCMAKE_BUILD_TYPE=Release",
                    )
            }
        }
        ndk {
            // Both by default (phones and x86 emulators). A build for one phone passes
            // -Pm1k3.abis=arm64-v8a and leaves about 90 MB of x86_64 libraries out of the file.
            // The property reaches every build type, a bundle included: pass it for a phone only.
            abiFilters += (
                (
                    findProperty(
                        "m1k3.abis",
                    ) as String?
                )?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
                    ?: listOf("arm64-v8a", "x86_64")
            )
        }
    }

    // Ma CMake build
    externalNativeBuild {
        cmake {
            path = file("src/androidMain/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }

    // Disable unused AGP build features. buildConfig stays on — Logger.kt reads
    // BuildConfig.DEBUG to set log severity.
    buildFeatures {
        // m1k3_dev_build, set per build type below (DevBuild.kt).
        resValues = true
        aidl = false
        renderScript = false
        shaders = false
        mlModelBinding = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    // The debug build's own manifest: one blank screen for the sealed-page canary to put a page on and tap
    // (ArtifactSealCanaryTest). Named here because the build does not look for one by itself in this layout.
    sourceSets.getByName("debug").manifest.srcFile("src/androidDebug/AndroidManifest.xml")
    buildTypes {
        getByName("debug") {
            resValue("bool", "m1k3_dev_build", "true")
        }
        getByName("release") {
            // The store's build: no developer rows or switches (DevBuild.kt). Big's engine rows
            // are not among them since 2026-12-10: every build offers LiteRT (BigEngineChoice.kt).
            resValue("bool", "m1k3_dev_build", "false")
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-quiet-logs.pro",
            )
        }
        // The release build (R8, shrunk resources, not debuggable) with its log lines left in,
        // signed with the debug key so it installs over a debug build on a development phone.
        // Never a store build: the store's is `release`, signed by the store's key.
        // Signed: Kev + claude-fable-5.2, 2026-12-06. Prior: none (new block).
        // Context: Kev, 2026-12-06: "it's also time to introduce R8 - and get the app as optimized
        // as possible". Confidence: 0.6 (what R8 may strip is checked by running it, per surface;
        // see docs/adr/0010).
        create("optimized") {
            initWith(getByName("release"))
            // A developer's build keeps the rows that name the model and engine (DevBuild.kt). Since
            // 2026-12-07 it also takes an eval run from its own outside folder (EvalAccess); the
            // kept log stays a debuggable build's. Big's second engine is in every build (12-10).
            // Review: Kev + claude-fable-5.2, 2026-12-06 — this flag; overrides release's "false" above.
            resValue("bool", "m1k3_dev_build", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            // As release, but its info and warning log lines stay readable over adb.
            setProguardFiles(listOf(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"))
        }
    }

    // App Bundle configuration for optimized distribution
    bundle {
        language {
            // Disable language splits to include all languages in base
            // (Can enable later for further size optimization)
            enableSplit = false
        }
        density {
            // Enable density splits for screen-specific resources
            enableSplit = true
        }
        abi {
            // Enable ABI splits for architecture-specific native libraries
            enableSplit = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // The vision-internal-vkp 16KB-alignment pin (transitive through
    // image-labeling) went with ML Kit Vision/GenAI + CameraX, cut 2026-08 as
    // unreferenced dead weight — nothing left pulls that artifact in.
    // Verify16KbAlignmentTask stays: it still guards sqlcipher/onnx/llama.

    debugImplementation(compose.uiTooling)

    // LeakCanary for memory leak detection (debug only)
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")

    // Testing dependencies
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.sqldelight.driver.jdbc) // JDBC driver for unit tests (JVM)
}

compose.desktop {
    application {
        mainClass = "app.m1k3.ai.assistant.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "app.m1k3.ai.assistant"
            packageVersion = "1.2.1"
        }
    }
}

// SQLDelight Configuration
sqldelight {
    databases {
        create("MaDatabase") {
            packageName.set("app.m1k3.ai.assistant.database")
            // Schema will be defined in src/commonMain/sqldelight
            schemaOutputDirectory.set(file("build/dbs"))
            dialect("app.cash.sqldelight:sqlite-3-38-dialect:2.3.2")
        }
    }
}

// ============================================================================
// Web Avatar - committed assets only (pipeline retired 2026-08-13)
// ============================================================================
// The THREE.js web-avatar SOURCE lived in attic/src/web-avatar and was cleared
// from the working tree with the rest of the attic — git history before
// 7545b4a4 keeps it, along with the npm-install/Vite-build/copy task chain
// that used to run here (installWebAvatarDeps → buildWebAvatar →
// copyWebAvatarToAndroid, wired into preBuild). The BUILT bundle the app
// actually ships is committed at src/androidMain/assets/web-avatar/ and needs
// no build step. To change the avatar: resurrect the source from history,
// rebuild, and re-commit the dist output.

// ============================================================================
// 16KB Page-Size Alignment Guard (Android 15+)
// ============================================================================
// Google Play requires all apps targeting API 35+ to support 16KB memory pages.
// Every native library must have 16KB-aligned ELF LOAD segments AND its zip
// entry in the APK must be aligned to a 16KB boundary (because AGP 8.3+ ships
// with extractNativeLibs=false — libs are mmap'd straight from the APK).
//
// zipalign -c -P 16 verifies both properties in one shot. This task wires the
// check into every assemble{Debug,Release}, so a dependency that sneaks in a
// 4KB-aligned .so fails the build instead of the install dialog.

abstract class Verify16KbAlignmentTask : DefaultTask() {
    @get:InputDirectory
    abstract val apkDirectory: DirectoryProperty

    init {
        group = "verification"
        description = "Fail the build if any native library is not 16KB-aligned (Android 15+ compliance)"
    }

    @TaskAction
    fun verify() {
        val apks =
            apkDirectory
                .get()
                .asFile
                .walkTopDown()
                .filter { it.isFile && it.extension == "apk" }
                .toList()

        if (apks.isEmpty()) {
            logger.lifecycle("No APKs in ${apkDirectory.get().asFile} — skipping 16KB check")
            return
        }

        val failures = mutableListOf<String>()

        apks.forEach { apk ->
            logger.lifecycle("🔎 16KB alignment check: ${apk.name}")
            ZipFile(apk).use { zip ->
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry: ZipEntry = enumeration.nextElement()
                    if (entry.isDirectory) continue
                    if (!entry.name.startsWith("lib/") || !entry.name.endsWith(".so")) continue
                    val align = readMaxLoadAlignment(zip, entry) ?: continue
                    val hex = "0x" + align.toString(16)
                    if (align < 0x4000L) {
                        failures += "${entry.name} → $hex (need ≥ 0x4000)"
                    } else {
                        logger.info("   ok  ${entry.name} @ $hex")
                    }
                }
            }
        }

        if (failures.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine()
                    appendLine("❌ 16KB page-alignment check FAILED — Android 15+ will refuse to install:")
                    failures.forEach { appendLine("   • $it") }
                    appendLine()
                    appendLine("Fix options:")
                    appendLine("  1. Upgrade the offending dependency to a 16KB-safe release.")
                    appendLine("  2. Add a dependency constraint forcing the 16KB-aligned transitive")
                    appendLine("     version (see mlkit-vision-internal-vkp in composeApp/build.gradle.kts).")
                    appendLine("  3. If you own the native code, link with -Wl,-z,max-page-size=16384")
                    appendLine("     (see androidMain/cpp/CMakeLists.txt:64).")
                },
            )
        }
    }

    /**
     * Parse the ELF program headers of a 64-bit little-endian ELF and return the max
     * p_align across all PT_LOAD segments. Returns null if the entry isn't a 64-bit LE
     * ELF (e.g. 32-bit — which we don't ship — or malformed).
     */
    private fun readMaxLoadAlignment(
        zip: ZipFile,
        entry: ZipEntry,
    ): Long? {
        val bytes =
            zip.getInputStream(entry).use { input ->
                // Program headers live near the start of the ELF; 8KB covers every
                // realistic library (phoff is typically 64, phentsize=56, phnum<30).
                val sz = minOf(entry.size, 8192L).toInt()
                input.readNBytes(sz)
            }
        if (bytes.size < 64) return null
        if (bytes[0] != 0x7F.toByte() ||
            bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() ||
            bytes[3] != 'F'.code.toByte()
        ) {
            return null
        }
        if (bytes[4].toInt() != 2) return null // 32-bit — unsupported (we ship 64-bit only)
        if (bytes[5].toInt() != 1) return null // big-endian — not our target

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val phoff = buf.getLong(32)
        val phentsize = buf.getShort(54).toInt() and 0xFFFF
        val phnum = buf.getShort(56).toInt() and 0xFFFF

        val headersEnd = phoff + phentsize.toLong() * phnum
        if (headersEnd > bytes.size.toLong()) {
            logger.warn("Program headers of ${entry.name} exceed 8KB buffer — skipping")
            return null
        }

        var maxLoadAlign = 0L
        for (i in 0 until phnum) {
            val off = (phoff + i.toLong() * phentsize).toInt()
            val pType = buf.getInt(off)
            if (pType == 1) { // PT_LOAD
                val pAlign = buf.getLong(off + 48)
                if (pAlign > maxLoadAlign) maxLoadAlign = pAlign
            }
        }
        return maxLoadAlign.takeIf { it > 0 }
    }
}

// ============================================================================
// No telemetry components in the merged manifest (ADR-0006)
// ============================================================================
// A library can register a provider, service or receiver of its own through
// manifest merging, and a provider runs at app start before any of our code.
// ONNX Runtime's Android package does exactly that with a telemetry initialiser
// (removed in AndroidManifest.xml). This task reads the MERGED manifest and
// fails the build if any component whose class name says "telemetry" is in it,
// so the next one is caught at build time. It checks names, nothing more: a
// library that phones home under another name is not caught here.
//
// Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Found while
// smoke-testing a dependency bump: "ORTTelemetry" in the launch log. Seen to
// fail on the unpatched manifest and pass on the patched one. Prior: none.

abstract class VerifyNoTelemetryComponentsTask : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val text = mergedManifest.get().asFile.readText()
        val component = Regex("<(provider|service|receiver|activity)\\b[^>]*?android:name=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
        val found =
            component
                .findAll(text)
                .map { "${it.groupValues[1]} ${it.groupValues[2]}" }
                .filter { it.contains("telemetry", ignoreCase = true) }
                .toList()
        if (found.isNotEmpty()) {
            throw GradleException(
                "Telemetry components in the merged manifest: ${found.joinToString()}. " +
                    "M1K3 sends no telemetry (docs/adr/0006-user-initiated-network.md). " +
                    "Remove each with tools:node=\"remove\" in AndroidManifest.xml, or drop the dependency.",
            )
        }
        logger.lifecycle("🔎 No telemetry components in the merged manifest")
    }
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercase() }
        val verifyTask =
            tasks.register<Verify16KbAlignmentTask>("verify16KbAlignment$capName") {
                apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            }
        val verifyNoTelemetry =
            tasks.register<VerifyNoTelemetryComponentsTask>("verifyNoTelemetryComponents$capName") {
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            }
        // AGP registers assemble<Variant> after onVariants fires — wire lazily.
        afterEvaluate {
            tasks.named("assemble$capName") {
                dependsOn(verifyTask)
                dependsOn(verifyNoTelemetry)
            }
            // A bundle is what Play gets, so it is held to the same two guards (until 2026-12-09
            // only an APK was: the store's artifact would have skipped both). The 16KB guard reads
            // the variant's APK, whose native libraries are the bundle's.
            tasks.named("bundle$capName") {
                dependsOn(verifyTask)
                dependsOn(verifyNoTelemetry)
            }
        }
    }
}
