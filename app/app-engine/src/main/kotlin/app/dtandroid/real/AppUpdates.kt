// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.AppUpdate
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.ui.UpdateUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Owner, 20 Dec 2026: "pull updates from GitHub without downloading and installing the APK by hand".
 *
 * Checks main's newest commits on GitHub (public API, no account) for the newest one CI made a release for
 * ([AppUpdate.pick]), downloads that release's APK of this build (lpl or plain) into the app's cache and hands it to
 * Android's package installer. The first update asks the owner to allow dt-android to install apps (Android's page,
 * opened from here) and to confirm; Android 12 and later may install the next ones without a question once dt-android
 * itself installed the app. With "check when the app opens" on, the check runs at most every [INTERVAL_MS] when the app
 * comes to the foreground and a banner offers the new build. Nothing is sent but the GitHub requests.
 */
object AppUpdates {
    data class State(
        val checking: Boolean = false,
        val offer: AppUpdate.Offer? = null,
        /** the last check found nothing newer */
        val upToDate: Boolean = false,
        val error: String? = null,
        /** download progress in per cent (null: not downloading) */
        val percent: Int? = null,
        val installing: Boolean = false,
        /** waiting for Android's "install unknown apps" permission (the install goes on when the app is back) */
        val waitingForPermission: Boolean = false,
        /** the banner over the lighttable (an offer the check when the app opened found, not dismissed) */
        val banner: Boolean = false,
        /** downloaded while the app was in the background: the install starts when the app is back (or from the notice) */
        val readyToInstall: Boolean = false,
        /** counts the activity's returns, so the settings read Android's permissions again */
        val resumes: Int = 0,
    ) {
        val busy: Boolean get() = checking || percent != null || installing
    }

    private const val API = "https://api.github.com/repos/${AppUpdate.REPOSITORY}"
    /** files of the repository at a commit (no API call, no rate limit) */
    private const val RAW = "https://raw.githubusercontent.com/${AppUpdate.REPOSITORY}"
    // owner, 25 Dec 2026: "it should tell you when an update is available": several builds a day came out while the check
    // ran at most every 6 hours (and right after an update it waited 6 hours again); now at most hourly, with one API
    // request per check (the releases are looked up on github.com, which has no hourly limit)
    private const val INTERVAL_MS = 60 * 60 * 1000L
    private const val COMMITS = 30
    /** at most this many of main's newest commits are asked for a release (each is a request) */
    private const val TRIES = 8
    private const val PREFS = "app_updates"
    const val ACTION_STATUS = "app.dtandroid.real.UPDATE_STATUS"
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 4311

    /** set by MainActivity (onStart / onStop): Android lets the app open a window only while it is in the foreground */
    @Volatile var foreground: Boolean = false

    /** the installer's question that came while the app was in the background (shown when the app is back) */
    @Volatile private var pendingConfirm: Intent? = null

    private val s = MutableStateFlow(State())
    val state: StateFlow<State> = s
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun auto(ctx: Context): Boolean = prefs(ctx).getBoolean("auto", true)

    fun setAuto(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("auto", on).apply()
        if (!on) s.update { it.copy(banner = false) }
    }

    private fun versionName(ctx: Context): String? =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()

    /**
     * Owner, 21 Dec 2026: one build for everyone (darktable + the LightPhotoLibrary add-on, off until it is turned on), so
     * every install takes dt-android-arm64-v8a.apk; a plain build (darktable only) moves to it with its photos and edits
     * (same application id and key).
     */
    @Suppress("UNUSED_PARAMETER")
    private fun plain(ctx: Context): Boolean = false

    /** The settings section's values. */
    fun ui(ctx: Context, st: State): UpdateUi {
        val build = AppUpdate.build(versionName(ctx))
        val buildLine = if (build != null) AppText.get(R.string.update_this_build, build.sha12) else AppText.get(R.string.update_local_build)
        // owner, 25 Dec 2026: one button; while it works its label says what it does, the line under it stays short
        val busyLabel = when {
            st.installing -> AppText.get(R.string.update_installing)
            st.percent != null -> AppText.get(R.string.update_downloading, st.percent)
            st.checking -> AppText.get(R.string.update_checking)
            else -> null
        }
        val status = when {
            busyLabel != null -> null
            st.waitingForPermission -> AppText.get(R.string.update_allow)
            st.error != null -> st.error
            st.offer != null -> AppText.get(R.string.update_offered, AppUpdate.day(st.offer.date), (st.offer.apk.bytes + 999_999) / 1_000_000)
            st.upToDate -> AppText.get(R.string.update_up_to_date)
            else -> null
        }
        return UpdateUi(auto(ctx), buildLine, status, st.busy, canInstall = st.offer != null, overlay = overlay(ctx),
            news = st.offer?.let { newsLines(it) } ?: emptyList(), busyLabel = busyLabel,
            detail = st.offer?.let { AppUpdate.plainTitle(it.title) })
    }

    /**
     * Owner, 20 Dec 2026: Android's "display over other apps" for dt-android. With it Android lets the app open a window
     * from the background (the installer's question when a download ends while another app is open, the app itself
     * after an update); without it the question waits for the app to come back and a notification says so.
     */
    fun overlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    private fun mayOpenWindows(ctx: Context): Boolean = foreground || overlay(ctx)

    /** "show over other apps" tapped: Android's page for it (both ways: the owner switches it there). */
    fun openOverlaySettings(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")))
        }
    }

    fun offerText(o: AppUpdate.Offer): String = AppText.get(R.string.update_available, AppUpdate.day(o.date), o.title)

    /** the offer's "what's new" lines, and "and N more" when some are left out */
    fun newsLines(o: AppUpdate.Offer): List<String> =
        o.news + (if (o.moreNews > 0) listOf(AppText.get(R.string.update_news_more, o.moreNews)) else emptyList())

    fun bannerText(o: AppUpdate.Offer): String = AppText.get(R.string.update_banner, AppUpdate.day(o.date))

    /** The app came to the foreground: check when the owner wants it and the last check is old enough. */
    fun checkIfDue(ctx: Context) {
        val p = prefs(ctx)
        if (!auto(ctx) || s.value.busy) return
        if (System.currentTimeMillis() - p.getLong("last", 0) < INTERVAL_MS) return
        check(ctx, fromStart = true)
    }

    /**
     * "check now" (or the check when the app opens: [fromStart] keeps a failure quiet). A newer build shows the banner
     * over the lighttable either way (owner, 25 Dec 2026), until "later" or the install.
     */
    fun check(ctx: Context, fromStart: Boolean = false) {
        if (s.value.busy) return
        val app = ctx.applicationContext
        s.update { it.copy(checking = true, error = null, upToDate = false) }
        AppEngine.scope.launch(Dispatchers.IO) {
            val result = runCatching { find(app) }
            prefs(app).edit().putLong("last", System.currentTimeMillis()).apply()
            result.onSuccess { o ->
                val dismissed = prefs(app).getString("dismissed", null)
                s.update { it.copy(checking = false, offer = o, upToDate = o == null,
                    banner = o != null && o.sha12 != dismissed) }
            }.onFailure { e ->
                s.update { it.copy(checking = false, error = if (fromStart) null else AppText.get(R.string.update_failed, e.message ?: e.toString())) }
            }
        }
    }

    /** The banner's "later": no banner again for this build (a newer one shows it again). */
    fun later(ctx: Context) {
        s.value.offer?.let { prefs(ctx).edit().putString("dismissed", it.sha12).apply() }
        s.update { it.copy(banner = false) }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "dt-android-updater")
        try {
            val code = conn.responseCode
            if (code == 404) throw NoSuchElementException()
            if (code != 200) throw java.io.IOException("GitHub answered HTTP $code")
            return conn.inputStream.use { it.readBytes().decodeToString() }
        } finally { conn.disconnect() }
    }

    /**
     * The release file at [url] (github.com's download link: no API call, no hourly limit) and its size, or null when
     * there is none (404). Asks for its first byte only; the size is the total in Content-Range.
     */
    private fun releasedApk(url: String): AppUpdate.Apk? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "dt-android-updater")
        conn.setRequestProperty("Range", "bytes=0-0")
        try {
            return when (val code = conn.responseCode) {
                404 -> null
                206 -> AppUpdate.Apk(url, conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L)
                200 -> AppUpdate.Apk(url, conn.contentLengthLong.coerceAtLeast(0L))
                else -> throw java.io.IOException("GitHub answered HTTP $code")
            }
        } finally { conn.disconnect() }
    }

    private fun find(ctx: Context): AppUpdate.Offer? {
        val commits = json.parseToJsonElement(get("$API/commits?sha=main&per_page=$COMMITS")).jsonArray.map { e ->
            val o = e.jsonObject
            val c = o["commit"]!!.jsonObject
            AppUpdate.Commit(o["sha"]!!.jsonPrimitive.content,
                c["message"]!!.jsonPrimitive.content.lineSequence().first(),
                (c["committer"] as? JsonObject)?.get("date")?.jsonPrimitive?.content ?: "")
        }
        val name = AppUpdate.apkName(plain(ctx))
        var asked = 0
        val current = AppUpdate.build(versionName(ctx))
        val offer = AppUpdate.pick(current, commits) { c ->
            if (++asked > TRIES) return@pick null
            releasedApk("https://github.com/${AppUpdate.REPOSITORY}/releases/download/${AppUpdate.tag(c.sha)}/$name")
        } ?: return null
        // owner, 21 Dec 2026: a short "what's new": the changes since this build, in plain words from the offered commit's
        // docs/whats-new.json (the commit titles when it cannot be read), in the app's language
        val notes = runCatching { notes(get("$RAW/${commits.first { it.sha.startsWith(offer.sha12) }.sha}/${AppUpdate.NEWS_PATH}")) }
            .getOrDefault(emptyMap())
        val italian = AppText.get(R.string.update_lang) == "it"
        val (news, more) = AppUpdate.news(AppUpdate.since(current, commits, offer.sha12), notes, italian)
        return offer.copy(news = news, moreNews = more)
    }

    /** docs/whats-new.json: {"notes": {"133": {"en": "…", "it": "…"}, "145": null}} (null: internal, not listed) */
    private fun notes(text: String): Map<Int, AppUpdate.Note> {
        val root = json.parseToJsonElement(text).jsonObject["notes"]?.jsonObject ?: return emptyMap()
        return root.mapNotNull { (k, v) ->
            val pr = k.toIntOrNull() ?: return@mapNotNull null
            val o = v as? JsonObject
            pr to AppUpdate.Note((o?.get("en") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
                (o?.get("it") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)
        }.toMap()
    }

    private fun apkFile(ctx: Context) = File(ctx.cacheDir, "update/dt-android-update.apk")

    /** "download and install" (settings or the banner). */
    fun install(activity: Activity) {
        val o = s.value.offer ?: return
        if (s.value.busy) return
        val app = activity.applicationContext
        // already downloaded (while the app was away): straight to the installer
        if (s.value.readyToInstall && apkFile(app).isFile) { s.update { it.copy(banner = false) }; installOrAsk(app); return }
        s.update { it.copy(banner = false, error = null, percent = 0, waitingForPermission = false) }
        AppEngine.scope.launch(Dispatchers.IO) {
            val file = apkFile(app)
            val ok = runCatching { download(o.apk, file) }.onFailure { e ->
                s.update { it.copy(percent = null, error = AppText.get(R.string.update_install_failed, e.message ?: e.toString())) }
            }.isSuccess
            if (!ok) return@launch
            // the file must be this app (the installer also refuses another signing key)
            val pkg = app.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName
            if (pkg != app.packageName) {
                file.delete()
                s.update { it.copy(percent = null, error = AppText.get(R.string.update_install_failed, AppText.get(R.string.update_wrong_file))) }
                return@launch
            }
            s.update { it.copy(percent = null) }
            // owner, 20 Dec 2026: a download that ended while the app was in the background did nothing until "install"
            // was tapped again: now the install goes on at once when Android allows a window, else when the app is back
            if (mayOpenWindows(app)) installOrAsk(app)
            else {
                s.update { it.copy(readyToInstall = true) }
                notice(app, R.string.update_ready_notice)
            }
        }
    }

    private fun download(apk: AppUpdate.Apk, file: File) {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        val conn = URL(apk.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "dt-android-updater")
        try {
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: apk.bytes
            var done = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pc = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pc != s.value.percent) s.update { it.copy(percent = pc) }
                        }
                    }
                }
            }
            if (apk.bytes > 0 && done != apk.bytes) throw java.io.IOException("download cut short ($done of ${apk.bytes} bytes)")
            file.delete()
            if (!part.renameTo(file)) throw java.io.IOException("could not store the download")
        } finally {
            conn.disconnect()
            part.delete()
        }
    }

    /** Android's "install unknown apps" for dt-android first (once), then the package installer. */
    private fun installOrAsk(ctx: Context) {
        val app = ctx.applicationContext
        s.update { it.copy(readyToInstall = false) }
        if (!app.packageManager.canRequestPackageInstalls()) {
            s.update { it.copy(waitingForPermission = true) }
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { e -> s.update { it.copy(waitingForPermission = false, error = AppText.get(R.string.update_install_failed, e.message ?: e)) } }
            return
        }
        s.update { it.copy(waitingForPermission = false, installing = true) }
        AppEngine.scope.launch(Dispatchers.IO) {
            runCatching { session(app, apkFile(app)) }.onFailure { e -> failed(e.message ?: e.toString()) }
        }
    }

    /**
     * The activity is back: the installer's question that came while it was away shows now; a download that ended
     * while it was away installs; after Android's permission page the install waiting for it goes on, or stops.
     */
    fun resumed(activity: Activity) {
        s.update { it.copy(resumes = it.resumes + 1) }
        cancelNotice(activity)
        pendingConfirm?.let { confirm ->
            pendingConfirm = null
            runCatching { activity.startActivity(confirm) }.onFailure { e -> ended(activity, e.message ?: e.toString()) }
            return
        }
        if (s.value.readyToInstall) {
            if (apkFile(activity).isFile) installOrAsk(activity) else s.update { it.copy(readyToInstall = false) }
            return
        }
        if (!s.value.waitingForPermission) return
        if (activity.packageManager.canRequestPackageInstalls() && apkFile(activity).isFile) installOrAsk(activity)
        else s.update { it.copy(waitingForPermission = false) }
    }

    /** the installer asks the owner to confirm: shown now when Android allows a window, else when the app is back */
    internal fun confirm(ctx: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (mayOpenWindows(ctx) && runCatching { ctx.startActivity(intent) }.isSuccess) return
        pendingConfirm = intent
        notice(ctx, R.string.update_ready_notice)
    }

    private fun channel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, AppText.get(R.string.update_group), NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    /** a notification that opens the app (where the waiting step goes on) */
    private fun notice(ctx: Context, text: Int) {
        runCatching {
            val nm = channel(ctx)
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(NOTIFICATION_ID, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(ctx.applicationInfo.icon)
                .setContentTitle("dt-android")
                .setContentText(AppText.get(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        }
    }

    private fun cancelNotice(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
    }

    private fun session(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(file.length())
        // Android 12 and later: no question when dt-android installed the app it updates (UPDATE_PACKAGES_WITHOUT_USER_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // written at once (commit, not apply): Android ends this process as soon as the update is installed
            prefs(ctx).edit().putBoolean("updating", true).commit()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val status = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setAction(ACTION_STATUS), flags)
            session.commit(status.intentSender)
        }
    }

    internal fun failed(message: String) {
        s.update { it.copy(installing = false, error = AppText.get(R.string.update_install_failed, message)) }
    }

    /** the installer answered without installing (cancelled at the question, or an error) */
    internal fun ended(ctx: Context, message: String?) {
        prefs(ctx).edit().putBoolean("updating", false).apply()
        if (message != null) failed(message) else s.update { it.copy(installing = false) }
    }

    /**
     * Android installed the update and ended the app (the old process). Owner, 20 Dec 2026: the app reopens by itself
     * when Android allows it a window from the background ("show over other apps"); else a notification opens it. Only
     * after an update this app started (not after one installed by hand). Owner, 21 Dec 2026: it did not reopen: the
     * installer's "success" (delivered to the new process, sometimes before "package replaced") cleared the mark this
     * needs. Now either answer reopens the app, whichever comes first.
     */
    internal fun replaced(ctx: Context) {
        val p = prefs(ctx)
        if (!p.getBoolean("updating", false)) return
        p.edit().putBoolean("updating", false).remove("dismissed").commit()
        apkFile(ctx).delete()
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (overlay(ctx) && runCatching { ctx.startActivity(open) }.isSuccess) return
        notice(ctx, R.string.update_done_notice)
    }
}

/** The package installer's answers about an update session, and "this app was replaced" (owner, 20 Dec 2026). */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        AppText.use(ctx.resources)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) { AppUpdates.replaced(ctx); return }
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm == null) { AppUpdates.ended(ctx, "status $status"); return }
                AppUpdates.confirm(ctx, confirm)
            }
            // the update is installed (this is the new app): reopen it, as "package replaced" does
            PackageInstaller.STATUS_SUCCESS -> AppUpdates.replaced(ctx)
            PackageInstaller.STATUS_FAILURE_ABORTED -> AppUpdates.ended(ctx, null)
            else -> AppUpdates.ended(ctx, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status")
        }
    }
}
