// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
}

// CLAUDE.md rule 5 / PLAN.md 3.6: screen code (darkroom, app, lpl-shell, app-engine) may not contain literal
// colours or sizes or draw icons; the build of those modules fails otherwise.
val checkScreenRules by tasks.registering(Exec::class) {
    description = "Fail on literal colours, sizes or icon drawings in screen code (tools/app/check-screen-rules.py)"
    group = "verification"
    val script = rootDir.resolve("../tools/app/check-screen-rules.py")
    val report = layout.buildDirectory.file("check-screen-rules.txt")
    inputs.file(script)
    inputs.dir("darkroom/src/main")
    inputs.dir("app/src/main")
    inputs.dir("lpl-shell/src/main")
    inputs.dir("lpl-ui/src/main")
    inputs.dir("app-engine/src/main")
    inputs.dir("app-engine/src/lpl")
    inputs.dir("app-engine/src/plain")
    outputs.file(report)
    commandLine("python3", script.path)
    doFirst { report.get().asFile.parentFile.mkdirs() }
    doLast { report.get().asFile.writeText("passed\n") }
}

val checkScreenRulesSelfTest by tasks.registering(Exec::class) {
    description = "The rule check finds every violation in its fixtures and none in clean code"
    group = "verification"
    commandLine("python3", rootDir.resolve("../tools/app/check-screen-rules.py").path, "--self-test")
}

// Brief P9a item 2, P9b: the darktable side of the app (app-engine's main and plain sources) never names LightPhotoLibrary's
// code; it reaches the add-on only through LplHost, whose LightPhotoLibrary implementation is in the lpl build's own
// sources; only that build depends on :lpl and :lpl-ui, and :darkroom and :library never do
// (tools/app/check-lpl-boundary.py); the build of app-engine fails otherwise.
val checkLplBoundary by tasks.registering(Exec::class) {
    description = "Fail when the darktable side of the app names the LightPhotoLibrary agent outside the bridge"
    group = "verification"
    val script = rootDir.resolve("../tools/app/check-lpl-boundary.py")
    val report = layout.buildDirectory.file("check-lpl-boundary.txt")
    inputs.file(script)
    inputs.dir("app-engine/src/main")
    inputs.dir("app-engine/src/plain")
    inputs.file("app-engine/build.gradle.kts")
    inputs.dir("app-engine/src/lpl")
    inputs.file("darkroom/build.gradle.kts")
    inputs.file("library/build.gradle.kts")
    outputs.file(report)
    commandLine("python3", "-I", script.path)
    doFirst { report.get().asFile.parentFile.mkdirs() }
    doLast { report.get().asFile.writeText("passed\n") }
}

val checkLplBoundarySelfTest by tasks.registering(Exec::class) {
    description = "The LightPhotoLibrary boundary check finds every violation in its fixtures"
    group = "verification"
    commandLine("python3", "-I", rootDir.resolve("../tools/app/check-lpl-boundary.py").path, "--self-test")
}
