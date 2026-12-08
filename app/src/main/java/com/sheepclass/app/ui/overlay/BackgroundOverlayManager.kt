package com.sheepclass.app.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.sheepclass.app.SessionRuntimeState
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.prefs.AppSettings
import kotlin.math.abs

/**
 * Lightweight native WindowManager floating capsule & auto-expanding Q&A card.
 * Shown only when the app is in background, background assistant + floating overlay are enabled,
 * and SYSTEM_ALERT_WINDOW permission is granted.
 */
class BackgroundOverlayManager(
    private val context: Context,
    private val onRequestCatchup: () -> Unit,
    private val onMarkKeyPoint: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onDismissQuestion: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded: Boolean = false
    private var lastQuestionId: Long = -1L

    // Capsule views
    private lateinit var capsuleContainer: LinearLayout
    private lateinit var statusDotView: View
    private lateinit var capsuleTextView: TextView

    // Expanded panel views
    private lateinit var panelContainer: LinearLayout
    private lateinit var panelHeaderText: TextView
    private lateinit var liveTranscriptText: TextView
    private lateinit var qaContainer: LinearLayout
    private lateinit var qaQuestionText: TextView
    private lateinit var qaShortAnswerText: TextView
    private lateinit var qaDetailText: TextView
    private lateinit var qaToggleDetailBtn: TextView
    private lateinit var catchupContainer: LinearLayout
    private lateinit var catchupBodyText: TextView
    private lateinit var catchupBtn: TextView

    private var showDetailExpanded: Boolean = false

    fun update(
        visible: Boolean,
        runtime: SessionRuntimeState,
        settings: AppSettings
    ) {
        mainHandler.post {
            if (!visible) {
                hideInternal()
                return@post
            }
            ensureAttached()
            bindState(runtime, settings)
        }
    }

    fun hide() {
        mainHandler.post {
            hideInternal()
        }
    }

    private fun hideInternal() {
        val view = rootView ?: return
        runCatching { windowManager.removeViewImmediate(view) }
        rootView = null
        layoutParams = null
        isExpanded = false
        showDetailExpanded = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureAttached() {
        if (rootView != null) return

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 1. Collapsed Edge Capsule
        capsuleContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E61C2029"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        statusDotView = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#34C759"))
            }
        }
        capsuleContainer.addView(statusDotView, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
            marginEnd = dp(7)
        })
        capsuleTextView = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            text = "绵羊课堂"
        }
        capsuleContainer.addView(capsuleTextView)
        root.addView(capsuleContainer)

        // 2. Expanded Mini Panel / Q&A Card
        panelContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2171A21"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
        }

        // Header Row
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        panelHeaderText = TextView(context).apply {
            setTextColor(Color.parseColor("#9AA4B2"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val collapseBtn = makeChipButton("收起", Color.parseColor("#2B303C"), Color.parseColor("#CBD5E1")) {
            isExpanded = false
            syncVisibility()
        }
        headerRow.addView(panelHeaderText)
        headerRow.addView(collapseBtn)
        panelContainer.addView(headerRow)

        // Live transcript preview
        liveTranscriptText = TextView(context).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, dp(6))
        }
        panelContainer.addView(liveTranscriptText)

        // Active Teacher Question & Instant Answer Card
        qaContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242936"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#4D60A5FA"))
            }
        }
        qaQuestionText = TextView(context).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        qaShortAnswerText = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(2))
        }
        qaDetailText = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(4))
        }
        val qaFooterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(4), 0, 0)
        }
        qaToggleDetailBtn = makeChipButton("展开解析", Color.parseColor("#1E3A5F"), Color.parseColor("#93C5FD")) {
            showDetailExpanded = !showDetailExpanded
            qaDetailText.visibility = if (showDetailExpanded) View.VISIBLE else View.GONE
            qaToggleDetailBtn.text = if (showDetailExpanded) "收起解析" else "展开解析"
        }
        val qaDismissBtn = makeChipButton("知道了", Color.parseColor("#2D3342"), Color.parseColor("#94A3B8")) {
            onDismissQuestion()
        }
        qaFooterRow.addView(qaToggleDetailBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })
        qaFooterRow.addView(qaDismissBtn)

        qaContainer.addView(qaQuestionText)
        qaContainer.addView(qaShortAnswerText)
        qaContainer.addView(qaDetailText)
        qaContainer.addView(qaFooterRow)
        panelContainer.addView(qaContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        // Catchup Points Box
        catchupContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E292B"))
                cornerRadius = dp(12).toFloat()
            }
        }
        catchupBodyText = TextView(context).apply {
            setTextColor(Color.parseColor("#A7F3D0"))
            textSize = 12f
        }
        catchupContainer.addView(catchupBodyText)
        panelContainer.addView(catchupContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        // Bottom Action Row
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        catchupBtn = makeChipButton("走神速览", Color.parseColor("#26332D"), Color.parseColor("#6EE7B7")) {
            onRequestCatchup()
        }
        val keyPointBtn = makeChipButton("标重点", Color.parseColor("#3A2E1E"), Color.parseColor("#FCD34D")) {
            onMarkKeyPoint()
        }
        val openAppBtn = makeChipButton("回课堂", Color.parseColor("#1E3A8A"), Color.WHITE) {
            onOpenApp()
        }
        actionsRow.addView(catchupBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        actionsRow.addView(keyPointBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        actionsRow.addView(openAppBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panelContainer.addView(actionsRow)

        root.addView(panelContainer, LinearLayout.LayoutParams(dp(304), LinearLayout.LayoutParams.WRAP_CONTENT))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(110)
        }

        // Drag & tap support on capsule
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        capsuleContainer.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (downRawX - event.rawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = (startX + dx).coerceAtLeast(0)
                    params.y = (startY + dy).coerceAtLeast(dp(36))
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isExpanded = true
                        syncVisibility()
                    } else {
                        // Snap to nearest horizontal edge
                        val screenW = context.resources.displayMetrics.widthPixels
                        params.x = if (params.x > screenW / 2) screenW - dp(120) else dp(10)
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(root, params)
            rootView = root
            layoutParams = params
            syncVisibility()
        }
    }

    private fun bindState(runtime: SessionRuntimeState, settings: AppSettings) {
        val durationStr = ClassroomRepository.formatDurationReadable(runtime.elapsedMs)
        val q = runtime.activeTeacherQuestion
        if (q != null && q.id != lastQuestionId) {
            lastQuestionId = q.id
            isExpanded = true
            showDetailExpanded = false
            qaDetailText.visibility = View.GONE
            qaToggleDetailBtn.text = "展开解析"
        }

        val dotColor = when {
            runtime.isPaused -> Color.parseColor("#F59E0B")
            runtime.connectionState == AsrConnectionState.CONNECTED -> Color.parseColor("#34C759")
            runtime.connectionState == AsrConnectionState.ERROR -> Color.parseColor("#EF4444")
            else -> Color.parseColor("#38BDF8")
        }
        (statusDotView.background as? GradientDrawable)?.setColor(dotColor)

        capsuleTextView.text = if (q != null) "❓ 秒答 · $durationStr" else "绵羊 · $durationStr"
        panelHeaderText.text = "${settings.asrEngineType.shortName} · $durationStr" +
            if (runtime.isPaused) " (已暂停)" else ""

        val preview = runtime.draftText.ifBlank { runtime.latestFinalText }
        liveTranscriptText.text = if (preview.isNotBlank()) {
            preview
        } else {
            "正在后台聆听课堂语音…"
        }

        if (q != null) {
            qaContainer.visibility = View.VISIBLE
            qaQuestionText.text = "老师提问：${q.questionText}"
            qaShortAnswerText.text = q.shortAnswer
            qaDetailText.text = q.detailedAnswer
            qaToggleDetailBtn.visibility = if (q.detailedAnswer.isNotBlank()) View.VISIBLE else View.GONE
        } else {
            qaContainer.visibility = View.GONE
        }

        if (runtime.catchupPoints.isNotEmpty()) {
            catchupContainer.visibility = View.VISIBLE
            catchupBodyText.text = runtime.catchupPoints.joinToString("\n") { "• $it" }
        } else {
            catchupContainer.visibility = View.GONE
        }

        catchupBtn.text = if (runtime.isGeneratingCatchup) "速览中…" else "走神速览"
        syncVisibility()
    }

    private fun syncVisibility() {
        if (rootView == null) return
        capsuleContainer.visibility = if (isExpanded) View.GONE else View.VISIBLE
        panelContainer.visibility = if (isExpanded) View.VISIBLE else View.GONE
    }

    private fun makeChipButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: () -> Unit
    ): TextView {
        val density = context.resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val padV = (6 * density).toInt()
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 10 * density
            }
            setOnClickListener { onClick() }
        }
    }
}
