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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sheepclass.app.MainActivity
import com.sheepclass.app.R
import com.sheepclass.app.RecordingState
import com.sheepclass.app.SessionRuntimeState
import com.sheepclass.app.SheepClassApplication
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.SegmentTag
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.ui.overlay.BackgroundOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class RecordingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var observeJob: Job? = null
    private var overlayManager: BackgroundOverlayManager? = null
    private var lastNotificationUpdateMs: Long = 0L
    private var lastAlertedQuestionId: Long = -1L

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as SheepClassApplication).container
        val controller = container.sessionController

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

            ACTION_MARK_KEY_POINT -> {
                controller.applyQuickTag(SegmentTag.EXAM)
            }

            ACTION_STOP -> {
                overlayManager?.hide()
                serviceScope.launch {
                    controller.stopAndEndSession()
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP_SERVICE_ONLY -> {
                overlayManager?.hide()
                releaseWakeLock()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val runtime = controller.runtimeState.value
        val title = intent?.getStringExtra(EXTRA_TITLE)
            ?: runtime.sessionTitle.ifBlank { "绵羊课堂" }
        val isPaused = intent?.getBooleanExtra(EXTRA_IS_PAUSED, runtime.isPaused)
            ?: false

        if (isPaused) {
            releaseWakeLock()
        } else {
            acquireWakeLock()
        }

        val notification = buildOngoingNotification(
            title = title,
            isPaused = isPaused,
            runtime = runtime,
            settings = AppSettings()
        )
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

        ensureObserverStarted(container)
        return START_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        overlayManager?.hide()
        overlayManager = null
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureObserverStarted(container: com.sheepclass.app.AppContainer) {
        if (observeJob?.isActive == true) return
        val controller = container.sessionController
        val overlay = overlayManager ?: BackgroundOverlayManager(
            context = this,
            onRequestCatchup = { controller.requestRecentCatchup() },
            onMarkKeyPoint = { controller.applyQuickTag(SegmentTag.EXAM) },
            onOpenApp = {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                )
            },
            onDismissQuestion = { controller.dismissActiveQuestion() }
        ).also { overlayManager = it }

        observeJob = serviceScope.launch {
            combine(
                controller.runtimeState,
                container.settingsRepository.settingsFlow,
                container.isAppInForeground
            ) { runtime, settings, inForeground ->
                Triple(runtime, settings, inForeground)
            }.collect { (runtime, settings, inForeground) ->
                if (runtime.recordingState == RecordingState.IDLE) {
                    overlay.hide()
                    return@collect
                }

                val canOverlay = !inForeground &&
                    settings.backgroundAssistantEnabled &&
                    settings.floatingOverlayEnabled &&
                    Settings.canDrawOverlays(this@RecordingForegroundService)

                overlay.update(visible = canOverlay, runtime = runtime, settings = settings)

                // Silent Heads-Up Q&A fallback when in background and overlay is unavailable/disabled
                val activeQ = runtime.activeTeacherQuestion
                if (activeQ != null &&
                    activeQ.id != lastAlertedQuestionId &&
                    !inForeground &&
                    settings.backgroundAssistantEnabled &&
                    !canOverlay
                ) {
                    lastAlertedQuestionId = activeQ.id
                    postSilentQuestionAlert(activeQ)
                } else if (activeQ != null && canOverlay) {
                    lastAlertedQuestionId = activeQ.id
                }

                val now = System.currentTimeMillis()
                if (now - lastNotificationUpdateMs >= NOTIFICATION_THROTTLE_MS) {
                    lastNotificationUpdateMs = now
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(
                        NOTIFICATION_ID,
                        buildOngoingNotification(
                            title = runtime.sessionTitle.ifBlank { "绵羊课堂" },
                            isPaused = runtime.isPaused,
                            runtime = runtime,
                            settings = settings
                        )
                    )
                }
            }
        }
    }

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

    private fun ensureNotificationChannels() {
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
            if (manager.getNotificationChannel(CHANNEL_QA_ALERT) == null) {
                val qaChannel = NotificationChannel(
                    CHANNEL_QA_ALERT,
                    "老师提问静音秒答",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "后台识别到老师提问时静音弹出秒答横幅"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(qaChannel)
            }
        }
    }

    private fun postSilentQuestionAlert(question: TeacherQuestionEntity) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            105,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bigText = buildString {
            appendLine("提问：${question.questionText}")
            appendLine("秒答：${question.shortAnswer}")
            if (question.detailedAnswer.isNotBlank()) {
                append("解析：${question.detailedAnswer}")
            }
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_QA_ALERT)
            .setSmallIcon(R.drawable.sheepclass_icon_monochrome)
            .setContentTitle("老师提问秒答")
            .setContentText(question.shortAnswer)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(QA_ALERT_NOTIFICATION_ID, notification)
    }

    private fun buildOngoingNotification(
        title: String,
        isPaused: Boolean,
        runtime: SessionRuntimeState,
        settings: AppSettings
    ): Notification {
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

        val keyPointIntent = PendingIntent.getService(
            this,
            103,
            Intent(this, RecordingForegroundService::class.java).apply {
                action = ACTION_MARK_KEY_POINT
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

        val durationStr = ClassroomRepository.formatDurationReadable(runtime.elapsedMs)
        val headerTitle = if (settings.backgroundAssistantEnabled) {
            "$title · $durationStr · ${settings.asrEngineType.shortName}"
        } else {
            title
        }

        val latestText = runtime.draftText.ifBlank { runtime.latestFinalText }
        val statusText = when {
            isPaused -> "已暂停录音 · 点击返回课堂"
            settings.backgroundAssistantEnabled && latestText.isNotBlank() -> latestText
            else -> "远场降噪收音与实时转写中..."
        }
        val toggleLabel = if (isPaused) "继续录音" else "暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.sheepclass_icon_monochrome)
            .setContentTitle(headerTitle)
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, "标重点", keyPointIntent)
            .addAction(0, "结束课堂", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sheep_class_recording"
        private const val CHANNEL_QA_ALERT = "sheep_class_qa_alert"
        private const val NOTIFICATION_ID = 2001
        private const val QA_ALERT_NOTIFICATION_ID = 2002
        private const val NOTIFICATION_THROTTLE_MS = 1200L

        private const val ACTION_START_OR_UPDATE = "com.sheepclass.app.action.START_OR_UPDATE"
        private const val ACTION_PAUSE_RESUME = "com.sheepclass.app.action.PAUSE_RESUME"
        private const val ACTION_MARK_KEY_POINT = "com.sheepclass.app.action.MARK_KEY_POINT"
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
