// SPDX-License-Identifier: GPL-3.0-or-later
// Brief P9a-2 item 3: the contract between the darktable app (app.dtandroid) and the LightPhotoLibrary app with its
// bridge (app.dtandroid.lplshell): AIDL interfaces and the names both sides use. No logic. Both APKs compile it in and
// check API_VERSION when they connect. PLAN.md section 4.7.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dtandroid.lplapi"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
