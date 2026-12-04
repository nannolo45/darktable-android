// SPDX-License-Identifier: GPL-3.0-or-later
// Brief P9a item 1: darktable's own file naming, shared by the library, the darkroom and the LightPhotoLibrary agent:
// version sidecars (VersionFiles, VersionFolder, brief P3f), the LUT folder (lut3d's def_path, brief P6b) and atomic
// file writes. Pure Kotlin, no Android, and nothing of LightPhotoLibrary's protocol: the darktable app uses it without
// the agent (docs/design/lpl-addon.md, order of work step 1).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
