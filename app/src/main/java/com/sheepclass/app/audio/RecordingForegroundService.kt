package com.sheepclass.app.audio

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sheepclass.app.MainActivity
import com.sheepclass.app.R
import com.sheepclass.app.SheepClassApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RecordingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = (application as SheepClassApplication).container.sessionController

        when (intent?.action) {
            ACTION_PAUSE_RESUME -> {
                serviceScope.launch {
                    val state = controller.runtimeState.value
                    if (state.isRecording) {
                        controller.pauseRecording()
                    } else if (state.isPaused) {
                        controller.resumeRecording()
                    }
                }
            }

            ACTION_STOP -> {
                serviceScope.launch {
                    controller.stopAndEndSession()
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP_SERVICE_ONLY -> {
                releaseWakeLock()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val title = intent?.getStringExtra(EXTRA_TITLE)
            ?: controller.runtimeState.value.sessionTitle.ifBlank { "绵羊课堂" }
        val isPaused = intent?.getBooleanExtra(EXTRA_IS_PAUSED, controller.runtimeState.value.isPaused)
            ?: false

        if (isPaused) {
            releaseWakeLock()
        } else {
            acquireWakeLock()
        }

        val notification = buildNotification(title = title, isPaused = isPaused)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )

        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        val existing = wakeLock
        if (existing?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SheepClass::RecordingWakeLock")
        lock.setReferenceCounted(false)
        runCatching { lock.acquire(4 * 60 * 60 * 1000L) }
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        val existing = wakeLock
        if (existing != null) {
            runCatching {
                if (existing.isHeld) existing.release()
            }
            wakeLock = null
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "课堂远场转写保活",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "在息屏或后台切换应用时保持课堂录音与实时转写不中断"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(title: String, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, RecordingForegroundService::class.java).apply {
                action = ACTION_PAUSE_RESUME
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, RecordingForegroundService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = if (isPaused) "已暂停录音 · 点击返回课堂" else "远场降噪收音与实时转写中..."
        val toggleLabel = if (isPaused) "继续录音" else "暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.sheepclass_icon_monochrome)
            .setContentTitle(title)
            .setContentText(statusText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, "结束课堂", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sheep_class_recording"
        private const val NOTIFICATION_ID = 2001

        private const val ACTION_START_OR_UPDATE = "com.sheepclass.app.action.START_OR_UPDATE"
        private const val ACTION_PAUSE_RESUME = "com.sheepclass.app.action.PAUSE_RESUME"
        private const val ACTION_STOP = "com.sheepclass.app.action.STOP"
        private const val ACTION_STOP_SERVICE_ONLY = "com.sheepclass.app.action.STOP_SERVICE_ONLY"

        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_IS_PAUSED = "extra_is_paused"

        fun startOrUpdate(context: Context, title: String, isPaused: Boolean) {
            val intent = Intent(context, RecordingForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_PAUSED, isPaused)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, RecordingForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE_ONLY
            }
            runCatching {
                context.stopService(intent)
            }
        }
    }
}
