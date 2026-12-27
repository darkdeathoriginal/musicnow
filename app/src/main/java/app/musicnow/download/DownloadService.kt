package app.musicnow.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.musicnow.MainActivity
import app.musicnow.MusicNowApp
import app.musicnow.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** Keeps the process alive and shows progress while something is downloading. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val repository get() = (application as MusicNowApp).downloads
    private lateinit var wakeLock: PowerManager.WakeLock
    private var lastStartId = 0
    private val announced = mutableSetOf<String>()

    override fun onBind(intent: Intent?) = null

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS_CHANNEL, getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(DONE_CHANNEL, getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicNow:download")
            .apply { acquire(MAX_RUN_MS) }
        repository.items.value.filterNot { it.state.isActive }.mapTo(announced) { it.id }
        scope.launch {
            repository.items.sample(UPDATE_INTERVAL_MS).collect { items ->
                items.filter { it.state is DownloadState.Done && announced.add(it.id) }.forEach(::announce)
                val active = items.filter { it.state.isActive }
                if (active.isEmpty()) stop() else notifications.notify(PROGRESS_ID, progress(active))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        ServiceCompat.startForeground(
            this, PROGRESS_ID, progress(active()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (intent?.action == ACTION_CANCEL_ALL) repository.cancelAll()
        return START_NOT_STICKY
    }

    /** Android ends this kind of service after six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        repository.cancelAll()
        stop()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // does nothing if another download was started in the meantime
        stopSelf(lastStartId)
    }

    private fun active() = repository.items.value.filter { it.state.isActive }

    private fun progress(active: List<DownloadItem>): Notification {
        val current = active.lastOrNull { it.state !is DownloadState.Queued } ?: active.lastOrNull()
        val fraction = (current?.state as? DownloadState.Running)?.fraction
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, PROGRESS_CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(current?.title ?: getString(R.string.app_name))
            .setContentText(
                if (active.size > 1) resources.getQuantityString(R.plurals.more_waiting, active.size - 1, active.size - 1)
                else getString(R.string.downloading)
            )
            .setProgress(100, ((fraction ?: 0f) * 100).toInt(), fraction == null)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.cancel), cancel)
            .build()
    }

    private fun announce(item: DownloadItem) {
        val done = NotificationCompat.Builder(this, DONE_CHANNEL)
            .setSmallIcon(R.drawable.ic_check)
            .setContentTitle(item.title)
            .setContentText(getString(R.string.saved))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        notifications.notify(item.id, DONE_ID, done)
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val PROGRESS_CHANNEL = "progress"
        private const val DONE_CHANNEL = "done"
        private const val PROGRESS_ID = 1
        private const val DONE_ID = 2
        private const val ACTION_CANCEL_ALL = "app.musicnow.CANCEL_ALL"
        private const val UPDATE_INTERVAL_MS = 500L
        private const val MAX_RUN_MS = 6L * 60 * 60 * 1000

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }
}
