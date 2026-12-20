// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Owner, 20 Dec 2026: the app updates itself from this repository's GitHub releases, without a manual download.
 *
 * Every commit on main that CI built has a release `dt-android-<first 12 hex digits of the commit>` with the phone APKs
 * (dt-android-arm64-v8a.apk: the lpl build; darktable-arm64-v8a.apk: the plain build). The app's version name is that
 * tag (plus `-plain` in the plain build, `-noai` for an engine without AI), so the app knows the commit it was built from.
 * This file is the choice only (no network): given main's newest commits and the releases found for them, which build to
 * offer. Branch builds are never offered: only main's commits are looked at.
 */
object AppUpdate {
    const val REPOSITORY = "nannolo45/darktable-android"
    const val TAG_PREFIX = "dt-android-"

    /** The build the app is: its commit (12 hex digits) and which APK it came from. */
    data class Build(val sha12: String, val plain: Boolean, val noAi: Boolean)

    /** A commit of main, newest first in a list: its full hash, the first line of its message and its date (ISO 8601). */
    data class Commit(val sha: String, val title: String, val date: String)

    /** An APK of a release: where to download it and its size in bytes. */
    data class Apk(val url: String, val bytes: Long)

    /** What to offer: the commit, its APK and how many of main's commits are newer than this build (null: not known). */
    data class Offer(val sha12: String, val title: String, val date: String, val apk: Apk, val behind: Int?)

    private val VERSION = Regex("""^dt-android-([0-9a-f]{12})(-noai)?(-plain)?$""")

    /** The build of version name [versionName]; null for a local build or any name CI does not give. */
    fun build(versionName: String?): Build? {
        val m = VERSION.matchEntire(versionName?.trim() ?: return null) ?: return null
        return Build(m.groupValues[1], plain = m.groupValues[3].isNotEmpty(), noAi = m.groupValues[2].isNotEmpty())
    }

    /** The release tag of [sha] (the build with darktable's AI features: main's builds). */
    fun tag(sha: String): String = TAG_PREFIX + sha.take(12)

    /** The APK file name in a release for the plain build or the lpl build. */
    fun apkName(plain: Boolean): String = if (plain) "darktable-arm64-v8a.apk" else "dt-android-arm64-v8a.apk"

    /**
     * The newest of main's [commits] (newest first) that has an APK in [apks] (from [apkFor] for that commit), when it is
     * newer than [current]. Null when [current] is that commit or newer, or no commit before it has an APK. A build that
     * is not among [commits] (a branch build, a local build, or one older than the list) is offered the newest APK.
     * [apkFor] is asked newest first and only until the answer is known (each answer may cost a network request).
     */
    fun pick(current: Build?, commits: List<Commit>, apkFor: (Commit) -> Apk?): Offer? {
        val at = current?.let { b -> commits.indexOfFirst { it.sha.startsWith(b.sha12) } } ?: -1
        for ((i, c) in commits.withIndex()) {
            if (at in 0..i) return null
            val apk = apkFor(c) ?: continue
            return Offer(c.sha.take(12), c.title, c.date, apk, behind = if (at > 0) at else null)
        }
        return null
    }

    /** "2026-12-19T16:25:46Z" → "2026-12-19" (the date part of an ISO time; the text unchanged when it is not one). */
    fun day(iso: String): String = if (iso.length >= 10 && iso[4] == '-' && iso[7] == '-') iso.take(10) else iso
}
