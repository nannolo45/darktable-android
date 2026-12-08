// SPDX-License-Identifier: GPL-3.0-or-later
// Theme tokens (PLAN.md 3.6): tokens.json in this folder is the one data file
// for colours and sizes. It is packed as a Java resource
// (dtandroid/theme/tokens.json) and read at start; debug builds may override
// it with a theme.json in the app's folder (see the app module).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

abstract class PackTokens : DefaultTask() {
    /** every token file in this folder: tokens.json and the skins' and variants' override files (brief P12a: all of them) */
    @get:InputFiles abstract val tokenFiles: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun pack() {
        val out = outputDir.get().asFile.resolve("dtandroid/theme").apply { deleteRecursively(); mkdirs() }
        for (f in tokenFiles.files) f.copyTo(out.resolve(f.name))
    }
}

val packTokens = tasks.register<PackTokens>("packTokens") {
    tokenFiles.from(fileTree(layout.projectDirectory) { include("*.json") })
    outputDir.set(layout.buildDirectory.dir("generated/tokens"))
}

android {
    namespace = "app.dtandroid.ui.theme"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

androidComponents {
    onVariants { variant ->
        variant.sources.resources?.addGeneratedSourceDirectory(packTokens, PackTokens::outputDir)
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(platform("androidx.compose:compose-bom:2025.10.01"))
    api("androidx.compose.ui:ui")
    api("androidx.compose.ui:ui-text")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // brief P12a: DtTheme provides the skin's icon weight to the icon registry
    api(project(":ui-icons"))
    testImplementation("junit:junit:4.13.2")
}
