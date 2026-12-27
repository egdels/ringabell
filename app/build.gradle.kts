// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

import java.util.zip.GZIPInputStream
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val appVersion = providers.gradleProperty("appVersion").get()

// "1.2.3" or, before it, "1.2.3-rc4". Every one has a number of its own that only grows, or a phone
// would not take the next one: 1020304 for the fourth candidate, 1020399 for the release itself.
val versionNumber = Regex("(\\d+)\\.(\\d{1,2})\\.(\\d{1,2})(?:-rc(\\d{1,2}))?").matchEntire(appVersion)?.destructured
    ?.let { (major, minor, patch, candidate) ->
        val stage = if (candidate.isEmpty()) 99 else candidate.toInt()
        require(stage in 1..99 && (candidate.isEmpty() || stage < 99)) { "candidates are rc1 to rc98" }
        major.toInt() * 1_000_000 + minor.toInt() * 10_000 + patch.toInt() * 100 + stage
    } ?: throw GradleException("appVersion is $appVersion, but has to be like 1.2.3 or 1.2.3-rc4")
val shippedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val tinyasr = rootDir.resolve("external/tinyasr")
val tinyasrLibs = layout.buildDirectory.dir("tinyasr")

android {
    namespace = "de.schliweb.ringabell"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "de.schliweb.ringabell"
        minSdk = 29
        targetSdk = 37
        versionCode = versionNumber
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += shippedAbis }
        externalNativeBuild {
            cmake {
                arguments += "-DTINYASR_LIBS=${tinyasrLibs.get().asFile}"
                arguments += "-DTINYASR_INCLUDE=${tinyasr.resolve("include")}"
            }
        }
    }

    // Leaves out the encrypted dependency list, which F-Droid does not accept.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    ndkVersion = "28.0.13004108"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Stored as they are, so that the library can map them from the APK.
    androidResources { noCompress += listOf("tzf", "onnx") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
}

abstract class BuildTinyasrTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFile
    abstract val script: RegularFileProperty

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:OutputFiles
    abstract val libraries: ConfigurableFileCollection

    @get:Internal
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun build() {
        exec.exec {
            environment("ANDROID_NDK_HOME", ndk.get().asFile.path)
            commandLine(listOf(script.get().asFile.path, outputDirectory.get().asFile.path) + abis.get())
        }
    }
}

val buildTinyasr = tasks.register<BuildTinyasrTask>("buildTinyasr") {
    sources.from(tinyasr.resolve("src"), tinyasr.resolve("Cargo.toml"))
    script = rootDir.resolve("scripts/build-tinyasr.sh")
    abis = shippedAbis
    ndk = androidComponents.sdkComponents.ndkDirectory
    outputDirectory = tinyasrLibs
    libraries.from(shippedAbis.map { abi -> tinyasrLibs.map { it.file("$abi/libtinyasr.a") } })
}
tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) dependsOn(buildTinyasr)
}

abstract class UnpackModelsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val models: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun unpack() {
        val target = outputDirectory.get().asFile
        target.deleteRecursively()
        target.mkdirs()
        models.files.forEach { packed ->
            GZIPInputStream(packed.inputStream().buffered()).use { from ->
                target.resolve(packed.name.removeSuffix(".gz")).outputStream().use { from.copyTo(it) }
            }
        }
    }
}

/** The texts of the menu are written once, in the repository's root; the GPL is appended to the licenses. */
abstract class CopyDocumentsTask : DefaultTask() {
    /** One of each for every language, named after it. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val texts: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val licenses: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val gpl: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDirectory.get().asFile.resolve("docs")
        target.mkdirs()
        texts.forEach { it.copyTo(target.resolve(it.name), overwrite = true) }
        target.resolve("LICENSES.md").writeText(
            licenses.get().asFile.readText() +
                "\n## GNU General Public License, version 3\n\n```\n${gpl.get().asFile.readText()}```\n",
        )
    }
}

androidComponents {
    onVariants { variant ->
        val documents =
            tasks.register<CopyDocumentsTask>("copyDocuments${variant.name.replaceFirstChar { it.uppercase() }}") {
                texts.from(listOf("help/HELP", "PRIVACY").flatMap { name -> listOf("de", "en").map { rootDir.resolve("$name.$it.md") } })
                licenses = rootDir.resolve("OPEN-SOURCE-LICENSES.md")
                gpl = rootDir.resolve("LICENSE")
            }
        variant.sources.assets?.addGeneratedSourceDirectory(documents, CopyDocumentsTask::outputDirectory)
        val task = tasks.register<UnpackModelsTask>("unpackModels${variant.name.replaceFirstChar { it.uppercase() }}") {
            models.from(listOf("fr-de.tzf.gz", "en-es-it-pt.tzf.gz", "silero_vad.onnx.gz").map { tinyasr.resolve("models/$it") })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, UnpackModelsTask::outputDirectory)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
