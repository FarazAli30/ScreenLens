package app.screenlens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import kotlin.concurrent.thread

class JobService : Service() {
    private var working = false
    @Volatile private var current: Job? = null
    @Volatile private var cancelRequested = false
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val wake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "screenlens:jobs")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel("jobs", "Background jobs", NotificationManager.IMPORTANCE_LOW))
    }

    private fun notification(title: String, percent: Int): Notification {
        val cancel = PendingIntent.getService(this, 0, Intent(this, JobService::class.java).setAction("cancel"),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "jobs")
            .setSmallIcon(R.drawable.ic_convert)
            .setContentTitle(title)
            .setContentIntent(open)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") {
            cancelRequested = true
            current?.cancel()
            if (!working) stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(1, notification(current?.title ?: "Starting…", 0), type)
        if (!working) next()
        return START_NOT_STICKY
    }

    private fun toast(text: String) = mainExecutor.execute {
        Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
    }

    private fun next() {
        val job = JobQueue.pending.poll()
        if (job == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        working = true
        current = job
        cancelRequested = false
        wake.acquire(6 * 60 * 60 * 1000L)
        notifications.notify(1, notification(job.title, 0))
        toast("Started: ${job.title}")
        thread {
            var last = 0
            val result = runCatching {
                job.run(applicationContext) {
                    if (it > last) {
                        last = it
                        notifications.notify(1, notification(job.title, it))
                    }
                }
            }
            mainExecutor.execute {
                toast(result.getOrElse { if (cancelRequested) "Cancelled: ${job.title}" else "Failed: ${it.message}" })
                if (wake.isHeld) wake.release()
                working = false
                current = null
                JobQueue.finished++
                next()
            }
        }
    }

    /** Android 15+ limits how long this service type may run. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        JobQueue.pending.clear()
        cancelRequested = true
        current?.cancel()
        stopSelf()
    }
}
