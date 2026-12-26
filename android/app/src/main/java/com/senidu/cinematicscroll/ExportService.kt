package com.senidu.cinematicscroll

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PROGRESS_CHANNEL = "progress"
private const val RESULT_CHANNEL = "result"
private const val PROGRESS_ID = 1
private const val RESULT_ID = 2
private const val CANCEL = "cancel"

/** Shows the progress notification, which lets the app work while it is not on the screen. */
class ExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val exporter get() = (application as CinematicApp).exporter
    private var watching: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) exporter.cancel()
        val running = exporter.state.value as? ExportState.Running
        if (running == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (watching != null) return START_NOT_STICKY
        createChannels(this)
        try {
            val notification = progressNotification(running.progress)
            when {
                Build.VERSION.SDK_INT >= 35 ->
                    startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                Build.VERSION.SDK_INT >= 29 ->
                    startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else -> startForeground(PROGRESS_ID, notification)
            }
        } catch (error: IllegalStateException) {
            // Android allows a limited time per day. The video goes on while the app is open.
            Log.w("Export", "Background work not allowed now", error)
            stopSelf()
            return START_NOT_STICKY
        }
        // Keeps the processor awake when the screen turns off.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CinematicScroll:export")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        watching = scope.launch {
            exporter.state.collect { state ->
                if (state is ExportState.Running) {
                    manager().notify(PROGRESS_ID, progressNotification(state.progress))
                    delay(700) // Android ignores notifications that change too often.
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 and later: the daily time for background work is used up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        exporter.cancel("Android stopped the background work because it took too long today. Keep the app open and try again.")
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun progressNotification(progress: Float): Notification {
        val percent = (progress * 100).toInt()
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, ExportService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, PROGRESS_CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle("Making your video")
            .setContentText("$percent%")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(this))
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }
}

/** Tells someone who left the app how it ended. Android drops it if notifications are off. */
@SuppressLint("NotificationPermission")
fun notifyResult(context: Context, result: ExportState) {
    val (title, text) = when (result) {
        is ExportState.Done -> "Your video is ready" to result.video.title
        is ExportState.Failed -> "Your video could not be made" to result.message
        else -> return
    }
    createChannels(context)
    context.manager().notify(
        RESULT_ID,
        Notification.Builder(context, RESULT_CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build(),
    )
}

fun hideResult(context: Context) = context.manager().cancel(RESULT_ID)

private fun Context.manager() = getSystemService(NotificationManager::class.java)

private fun openApp(context: Context) = PendingIntent.getActivity(
    context, 0,
    // The same intent as the app's icon, so it returns to the open app instead of starting a second one.
    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE,
)

private fun createChannels(context: Context) = context.manager().createNotificationChannels(
    listOf(
        NotificationChannel(PROGRESS_CHANNEL, "Video progress", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel(RESULT_CHANNEL, "Finished videos", NotificationManager.IMPORTANCE_DEFAULT),
    ),
)
