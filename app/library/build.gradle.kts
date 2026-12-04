// SPDX-License-Identifier: GPL-3.0-or-later
// Brief P8a: the standalone library: the index of photos (folders read in place, photos copied into the app, photos
// from LightPhotoLibrary), its scan and the read-only XMP reader. Pure Kotlin: no Android classes, so it runs in JVM
// tests; the app gives it Android's SQLite ([app.dtandroid.library.Sql]) and Android's EXIF reader. The JVM tests use
// the SQLite JDBC driver as the same database (test only, not in the APK).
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
    // darktable's sidecar names of versions (VersionFiles, brief P3f; module :sidecars since P9a)
    implementation(project(":sidecars"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.50.3.0")
}

tasks.test {
    // brief P8a: the scan timing lines go to the build log
    addTestOutputListener { _, e -> if (e.message.startsWith("P8A_TIMING")) logger.lifecycle(e.message.trim()) }
}
