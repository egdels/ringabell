// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

import java.util.zip.GZIPInputStream
import javax.inject.Inject

// RingABell for macOS and Linux: Swing, which comes with Java, and the same core as the phone.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    // 25: tinyasr is called through java.lang.foreign, without a bridge in C.
    jvmToolchain(25)
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.flatlaf)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
}

abstract class BuildTinyasrTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val script: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun build() {
        exec.exec { commandLine(script.get().asFile.path, outputDirectory.get().asFile.path) }
    }
}

/** Everything the program needs beside Java, in one folder: jars, library, models, texts. */
abstract class StageTask @Inject constructor(private val files: FileSystemOperations) : DefaultTask() {
    @get:Classpath
    abstract val jars: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val models: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val texts: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun stage() {
        files.sync {
            from(jars, libraries, texts)
            into(outputDirectory)
        }
        for (packed in models) {
            val target = outputDirectory.get().asFile.resolve(packed.name.removeSuffix(".gz"))
            GZIPInputStream(packed.inputStream()).use { source -> target.outputStream().use { source.copyTo(it) } }
        }
    }
}

val tinyasr = rootDir.resolve("external/tinyasr")

val buildTinyasr = tasks.register<BuildTinyasrTask>("buildTinyasr") {
    script = rootDir.resolve("scripts/build-tinyasr-desktop.sh")
    sources.from(tinyasr.resolve("src"), tinyasr.resolve("Cargo.toml"), tinyasr.resolve("Cargo.lock"))
    outputDirectory = layout.buildDirectory.dir("tinyasr")
}

// scripts/package-desktop.sh makes the program from this folder.
val stage = tasks.register<StageTask>("stage") {
    jars.from(tasks.jar, configurations.runtimeClasspath)
    libraries.from(buildTinyasr.map { task -> task.outputDirectory.asFileTree.matching { include("libtinyasr.*") } })
    models.from(tinyasr.resolve("models/fr-de.tzf.gz"), tinyasr.resolve("models/en-es-it-pt.tzf.gz"),
        tinyasr.resolve("models/silero_vad.onnx.gz"))
    texts.from(
        rootDir.resolve("help/HELP-desktop.de.md"), rootDir.resolve("help/HELP-desktop.en.md"),
        rootDir.resolve("PRIVACY.de.md"), rootDir.resolve("PRIVACY.en.md"),
        rootDir.resolve("OPEN-SOURCE-LICENSES.md"), rootDir.resolve("LICENSE"),
        layout.projectDirectory.file("icon/ringabell.png"),
    )
    outputDirectory = layout.buildDirectory.dir("stage")
}

tasks.jar { archiveBaseName = "ringabell" }

tasks.test {
    useJUnit()
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true")
    val staged = stage.flatMap { it.outputDirectory }
    inputs.dir(staged).withPathSensitivity(PathSensitivity.RELATIVE)
    val folder = layout.buildDirectory.dir("stage").get().asFile.path
    systemProperty("ringabell.files", folder)
}
