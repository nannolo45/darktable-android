// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import app.dtandroid.darkroom.AppText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Brief P10b: keeps the process alive while AI jobs run (neural restore), as [ExportService] does for exports: a
 * foreground service of the `dataSync` type with a notification ("raw denoise · IMG_0001.CR2", the step, a bar, "n
 * waiting") and a cancel action (the running job and the waiting ones). The jobs run on the engine's AI thread from
 * [AiJobs]; this only shows them and stops when none is left.
 */
class AiJobService : Service() {
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppHost.init(application)
        if (intent?.action == ACTION_CANCEL) AiJobs.cancelAll()
        channel(this)
        startForeground(NOTIFICATION_ID, build(this, AiJobs.items.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watch == null) {
            watch = AppEngine.scope.launch {
                AiJobs.items.collect { list ->
                    val nm = getSystemService(NotificationManager::class.java)
                    if (list.none { it.active }) {
                        stopForeground(STOP_FOREGROUND_DETACH)
                        if (list.isNotEmpty()) nm.notify(NOTIFICATION_ID, build(this@AiJobService, list)) else nm.cancel(NOTIFICATION_ID)
                        stopSelf()
                        watch?.cancel()
                        watch = null
                    } else nm.notify(NOTIFICATION_ID, build(this@AiJobService, list))
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 stops a dataSync service after its time limit: the jobs go on in the process, the notification stays. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() {
        watch?.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "ai"
        const val NOTIFICATION_ID = 4302
        const val ACTION_CANCEL = "app.dtandroid.real.AI_CANCEL"

        fun channel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, AppText.get(R.string.aij_channel), NotificationManager.IMPORTANCE_LOW))
        }

        /** title, text and progress (0..100, null: none) of the notification for [list] */
        fun notice(list: List<AiJobs.Item>): Triple<String, String, Int?> {
            val running = list.firstOrNull { it.state == "running" }
            val waiting = list.count { it.state == "waiting" }
            if (running != null) {
                val more = if (waiting > 0) " · " + AppText.get(R.string.aij_n_waiting, waiting) else ""
                return Triple(running.title, (running.step ?: "") + more, ((running.progress ?: 0f) * 100).toInt())
            }
            if (waiting > 0) return Triple(AppText.get(R.string.aij_channel), AppText.get(R.string.aij_n_waiting, waiting), 0)
            val done = list.count { it.state == "done" }
            val failed = list.filter { it.state == "failed" }
            val text = buildString {
                append(AppText.get(R.string.aij_n_done, done))
                if (failed.isNotEmpty()) append(" · " + AppText.get(R.string.aij_n_failed, failed.size, failed.first().step ?: ""))
                list.count { it.state == "cancelled" }.takeIf { it > 0 }?.let { append(" · " + AppText.get(R.string.aij_n_cancelled, it)) }
            }
            return Triple(AppText.get(R.string.aij_finished), text, null)
        }

        fun build(ctx: Context, list: List<AiJobs.Item>): Notification {
            val (title, text, percent) = notice(list)
            val ongoing = list.any { it.active }
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(ctx.applicationInfo.icon)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
            if (ongoing) {
                b.setProgress(100, percent ?: 0, percent == null || percent == 0)
                val cancel = PendingIntent.getService(ctx, 2, Intent(ctx, AiJobService::class.java).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                b.addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, ctx.applicationInfo.icon), AppText.get(R.string.aij_cancel), cancel).build())
            }
            return b.build()
        }

        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, AiJobService::class.java)) }
                .onFailure { android.util.Log.w("dt-android", "AI job service not started: $it") }
        }
    }
}
