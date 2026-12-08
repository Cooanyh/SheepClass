package com.sheepclass.app.ui.classroom

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import com.sheepclass.app.data.db.SegmentTag
import com.sheepclass.app.ui.components.PulsingStatusDot
import com.sheepclass.app.ui.components.SheepEmptyHero
import com.sheepclass.app.ui.components.SheepIconPill
import com.sheepclass.app.ui.components.SheepMascot
import com.sheepclass.app.ui.components.SheepModelBadgePill
import com.sheepclass.app.ui.components.SheepTagBadge
import com.sheepclass.app.ui.components.SheepTopHeader
import com.sheepclass.app.ui.components.bouncyClick
import com.sheepclass.app.ui.components.resolveClassroomMascotState
import com.sheepclass.app.ui.theme.TagConfusedColor
import com.sheepclass.app.ui.theme.TagExamColor
import com.sheepclass.app.ui.theme.TagHomeworkColor
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sheepclass.app.RecordingState
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.AsrEngineType
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusConnecting
import com.sheepclass.app.ui.theme.StatusDisconnected
import com.sheepclass.app.ui.theme.StatusError
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomScreen(
    uiState: ClassroomUiState,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndEndSession: () -> Unit,
    onStartNewSession: () -> Unit,
    onRenameSession: (String) -> Unit,
    onSaveContext: (String, List<String>) -> Unit,
    onExtractHotwords: (String) -> List<String>,
    onReadOutlineUri: suspend (android.content.ContentResolver, android.net.Uri) -> String?,
    onToggleStar: (TranscriptSegmentEntity) -> Unit,
    onUpdateSegmentTag: (Long, String) -> Unit,
    onRequestCatchup: () -> Unit,
    onDismissCatchup: () -> Unit,
    onApplyQuickTag: (String) -> Unit,
    onClearError: () -> Unit,
    onDismissQuestion: () -> Unit,
    onOpenSessionDetail: (Long) -> Unit,
    onOpenQaTab: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModelSwitcher: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var showHotwordSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var selectedSegment by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var autoScrollEnabled by remember { mutableStateOf(true) }
    var isControlCollapsed by rememberSaveable { mutableStateOf(false) }
    val mascotState = remember(uiState.runtime, uiState.segments.isNotEmpty()) {
        resolveClassroomMascotState(
            runtime = uiState.runtime,
            hasSegments = uiState.segments.isNotEmpty()
        )
    }

    val hasTopOverlayBanner = uiState.runtime.activeTeacherQuestion != null ||
        uiState.runtime.catchupPoints.isNotEmpty()
    LaunchedEffect(hasTopOverlayBanner, uiState.runtime.isRecording) {
        if (hasTopOverlayBanner && uiState.runtime.isRecording) {
            isControlCollapsed = true
        }
    }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount == 0 || lastVisible >= layoutInfo.totalItemsCount - 2
        }
    }

    // Pause auto-scroll if user scrolls up intentionally
    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress && !isAtBottom) {
            autoScrollEnabled = false
        } else if (isAtBottom) {
            autoScrollEnabled = true
        }
    }

    val totalScrollItems = uiState.segments.size + if (uiState.runtime.draftText.isNotBlank()) 1 else 0
    LaunchedEffect(uiState.segments.size) {
        if (autoScrollEnabled && totalScrollItems > 0) {
            listState.animateScrollToItem(totalScrollItems - 1)
        }
    }
    LaunchedEffect(uiState.runtime.draftText) {
        if (autoScrollEnabled && totalScrollItems > 0 && uiState.runtime.draftText.isNotBlank()) {
            listState.scrollToItem(totalScrollItems - 1)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            onStartRecording()
        } else {
            Toast.makeText(context, "需要麦克风权限才能进行远场语音转写", Toast.LENGTH_LONG).show()
        }
    }

    fun launchWithPermissions() {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            onStartRecording()
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    Scaffold(
        modifier = Modifier.padding(bottom = 94.dp),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val (statusColor, statusLabel) = formatAsrStatusBadge(
                engineType = uiState.settings.asrEngineType,
                state = uiState.runtime.connectionState
            )
            val fullSubtitle = if (uiState.runtime.refiningCount > 0) {
                "$statusLabel · AI 校对中"
            } else {
                statusLabel
            }
            SheepTopHeader(
                title = uiState.runtime.sessionTitle.ifBlank { "绵羊课堂" },
                subtitle = fullSubtitle,
                statusDotColor = statusColor,
                onTitleClick = { showRenameDialog = true }
            ) {
                SheepModelBadgePill(
                    label = uiState.settings.activeLlmBadgeLabel(),
                    configured = uiState.settings.hasValidLlmCredentials(),
                    onClick = onOpenModelSwitcher
                )
                SheepIconPill(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "大纲与热词",
                    badgeCount = uiState.hotwords.size,
                    onClick = { showHotwordSheet = true }
                )
            }
        },
        bottomBar = {
            val isIdleEmpty = uiState.runtime.isIdle &&
                uiState.segments.isEmpty() &&
                !uiState.runtime.isSessionEnded

            AnimatedContent(
                targetState = isIdleEmpty,
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                },
                label = "classroomBottomControl"
            ) { compactIdle ->
                if (compactIdle) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .bouncyClick(scaleDown = 0.96f, haptic = true) {
                                    launchWithPermissions()
                                },
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(21.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "开始远场转写",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                } else {
                    val showPeekingMascot = uiState.segments.isNotEmpty() || uiState.runtime.draftText.isNotBlank()
                    val cardTopPadding by animateDpAsState(
                        targetValue = if (showPeekingMascot) 40.dp else 8.dp,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                        label = "peekingMascotTopPadding"
                    )
                    Box(modifier = Modifier.fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = showPeekingMascot,
                            enter = slideInVertically(
                                initialOffsetY = { it / 2 },
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 340f)
                            ) + fadeIn(tween(180)),
                            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(140)),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 26.dp)
                        ) {
                            SheepMascot(
                                state = mascotState,
                                audioLevel = uiState.audioLevel,
                                showSoundwave = false,
                                interactive = true,
                                modifier = Modifier.size(56.dp)
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, top = cardTopPadding, bottom = 8.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            shadowElevation = 4.dp
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedVisibility(
                                visible = uiState.runtime.isRecording || uiState.segments.isNotEmpty(),
                                enter = expandVertically(spring()) + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                QuickClassroomActionsBar(
                                    isGeneratingCatchup = uiState.runtime.isGeneratingCatchup,
                                    pendingQuickTag = uiState.runtime.pendingQuickTag,
                                    lastSegmentTag = uiState.segments.lastOrNull()?.tag.orEmpty(),
                                    hasDraft = uiState.runtime.draftText.isNotBlank(),
                                    onRequestCatchup = onRequestCatchup,
                                    onApplyQuickTag = onApplyQuickTag
                                )
                            }

                            val isRecordingOrPaused = uiState.runtime.isRecording || uiState.runtime.isPaused

                            AnimatedVisibility(
                                visible = isRecordingOrPaused && isControlCollapsed,
                                enter = expandVertically(spring()) + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                CompactRecordingControlRow(
                                    isRecording = uiState.runtime.isRecording,
                                    isSpeechActive = uiState.runtime.isSpeechActive,
                                    elapsedMs = uiState.runtime.elapsedMs,
                                    onPause = onPauseRecording,
                                    onResume = { launchWithPermissions() },
                                    onStop = onStopAndEndSession,
                                    onExpand = { isControlCollapsed = false }
                                )
                            }

                            AnimatedVisibility(
                                visible = isRecordingOrPaused && !isControlCollapsed,
                                enter = expandVertically(spring()) + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        AudioLevelWaveformBar(
                                            audioLevel = uiState.audioLevel,
                                            isRecording = uiState.runtime.isRecording,
                                            isPaused = uiState.runtime.isPaused,
                                            isSpeechActive = uiState.runtime.isSpeechActive,
                                            elapsedMs = uiState.runtime.elapsedMs,
                                            vadEnabled = uiState.settings.vadEnabled,
                                            audioEffectStatus = uiState.runtime.audioEffectStatus,
                                            dspMetrics = uiState.dspMetrics
                                        )
                                        IconButton(
                                            onClick = { isControlCollapsed = true },
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                                .size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = "收起波形",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    RecordingControlBar(
                                        recordingState = uiState.runtime.recordingState,
                                        isSessionEnded = uiState.runtime.isSessionEnded,
                                        hasSegments = uiState.segments.isNotEmpty(),
                                        onStart = { launchWithPermissions() },
                                        onPause = onPauseRecording,
                                        onResume = { launchWithPermissions() },
                                        onStop = onStopAndEndSession,
                                        onNewSession = onStartNewSession
                                    )
                                }
                            }

                            if (!isRecordingOrPaused) {
                                RecordingControlBar(
                                    recordingState = uiState.runtime.recordingState,
                                    isSessionEnded = uiState.runtime.isSessionEnded,
                                    hasSegments = uiState.segments.isNotEmpty(),
                                    onStart = { launchWithPermissions() },
                                    onPause = onPauseRecording,
                                    onResume = { launchWithPermissions() },
                                    onStop = onStopAndEndSession,
                                    onNewSession = onStartNewSession
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = !uiState.runtime.errorMessage.isNullOrBlank()) {
                    val msg = uiState.runtime.errorMessage.orEmpty()
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (msg.contains("设置") || msg.contains("鉴权")) {
                                TextButton(onClick = onOpenSettings) {
                                    Text("去设置")
                                }
                            }
                            IconButton(onClick = onClearError, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "关闭提示",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                TeacherQuestionBanner(
                    question = uiState.runtime.activeTeacherQuestion,
                    isAnalyzing = uiState.runtime.isAnalyzingQuestion,
                    totalQuestionCount = uiState.teacherQuestions.size,
                    onViewAllQuestions = onOpenQaTab,
                    onDismiss = onDismissQuestion
                )

                CatchupSummaryBanner(
                    points = uiState.runtime.catchupPoints,
                    onDismiss = onDismissCatchup
                )

                AnimatedVisibility(
                    visible = uiState.runtime.isSessionEnded && uiState.segments.isNotEmpty()
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (uiState.runtime.sessionId > 0L) {
                                    onOpenSessionDetail(uiState.runtime.sessionId)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (uiState.runtime.isGeneratingPostClass) {
                                    "正在生成课后全文、课堂汇报与思维导图…"
                                } else {
                                    "查看课后全文、汇报与思维导图 →"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (uiState.segments.isEmpty() && uiState.runtime.draftText.isBlank()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        SheepEmptyHero(
                            title = if (uiState.settings.hasValidAsrCredentials()) {
                                "远场收音已就绪"
                            } else {
                                "欢迎来到绵羊课堂"
                            },
                            subtitle = if (uiState.settings.hasValidAsrCredentials()) {
                                "坐教室后排也能清晰捕捉板书口述与老师提问。"
                            } else {
                                "先去右下角「设置」填入语音转写密钥，即可开始实时听课与 AI 整理。"
                            },
                            featureBadges = if (uiState.settings.hasValidAsrCredentials()) {
                                listOf("远场拾音", "提问雷达", "思维导图")
                            } else {
                                emptyList()
                            },
                            primaryActionLabel = if (!uiState.settings.hasValidAsrCredentials()) {
                                "去设置填入密钥"
                            } else if (uiState.hotwords.isEmpty()) {
                                "导入本课大纲 / 热词"
                            } else {
                                null
                            },
                            mascotState = mascotState,
                            audioLevel = uiState.audioLevel,
                            onPrimaryAction = if (!uiState.settings.hasValidAsrCredentials()) {
                                onOpenSettings
                            } else if (uiState.hotwords.isEmpty()) {
                                { showHotwordSheet = true }
                            } else {
                                null
                            },
                            secondaryActionLabel = if (uiState.settings.hasValidAsrCredentials() && uiState.hotwords.isNotEmpty()) {
                                "已加载 ${uiState.hotwords.size} 个课程热词 · 编辑"
                            } else {
                                null
                            },
                            onSecondaryAction = if (uiState.settings.hasValidAsrCredentials() && uiState.hotwords.isNotEmpty()) {
                                { showHotwordSheet = true }
                            } else {
                                null
                            }
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = uiState.segments,
                            key = { it.id }
                        ) { segment ->
                            FinalTranscriptCard(
                                segment = segment,
                                onClick = { selectedSegment = segment },
                                onToggleStar = { onToggleStar(segment) }
                            )
                        }

                        if (uiState.runtime.draftText.isNotBlank()) {
                            item(key = "live_draft") {
                                DraftTranscriptCard(draftText = uiState.runtime.draftText)
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !autoScrollEnabled && totalScrollItems > 0,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        autoScrollEnabled = true
                        scope.launch {
                            if (totalScrollItems > 0) {
                                listState.animateScrollToItem(totalScrollItems - 1)
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "回到底部",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("回到底部", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    if (showHotwordSheet) {
        HotwordContextSheet(
            initialOutline = uiState.session?.outlineText.orEmpty(),
            initialHotwords = uiState.hotwords,
            onReadUri = { uri -> onReadOutlineUri(context.contentResolver, uri) },
            onExtractHotwords = onExtractHotwords,
            onSave = onSaveContext,
            onDismiss = { showHotwordSheet = false }
        )
    }

    if (showRenameDialog) {
        RenameSessionDialog(
            currentTitle = uiState.runtime.sessionTitle,
            onConfirm = { newTitle ->
                onRenameSession(newTitle)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    selectedSegment?.let { seg ->
        SegmentDetailDialog(
            segment = seg,
            onToggleStar = { onToggleStar(seg) },
            onUpdateTag = { newTag ->
                onUpdateSegmentTag(seg.id, newTag)
                selectedSegment = seg.copy(tag = newTag)
            },
            onCopy = { text ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("绵羊课堂字幕", text))
                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { selectedSegment = null }
        )
    }
}

@Composable
private fun ConnectionStatusRow(
    engineType: AsrEngineType,
    state: AsrConnectionState,
    refiningCount: Int
) {
    val (dotColor, label) = formatAsrStatusBadge(engineType, state)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (refiningCount > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "· LLM 后台精修中",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun formatAsrStatusBadge(
    engineType: AsrEngineType,
    state: AsrConnectionState
): Pair<Color, String> {
    return when (state) {
        AsrConnectionState.CONNECTED -> StatusConnected to when (engineType) {
            AsrEngineType.OPENAI_AUDIO_SEGMENT -> "免费云端已就绪"
            AsrEngineType.DASHSCOPE_QWEN_SEGMENT -> "百炼切片已就绪"
            AsrEngineType.DASHSCOPE_REALTIME -> "百炼流式已连接"
            AsrEngineType.LOCAL_OFFLINE -> "本地离线已就绪"
            AsrEngineType.VOLC_REALTIME -> "火山语音已连接"
        }

        AsrConnectionState.CONNECTING -> StatusConnecting to when (engineType) {
            AsrEngineType.LOCAL_OFFLINE -> "正在加载本地离线模型…"
            else -> "正在连接${engineType.shortName}…"
        }

        AsrConnectionState.RECONNECTING -> StatusConnecting to "断线自动重连中（音频已缓存）"
        AsrConnectionState.ERROR -> StatusError to "连接异常"
        AsrConnectionState.DISCONNECTED -> StatusDisconnected to "未连接"
    }
}

@Composable
private fun FinalTranscriptCard(
    segment: TranscriptSegmentEntity,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasAccent = segment.isStarred || segment.tag.isNotEmpty()
    val accentBg = if (hasAccent) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.background
    }
    val accentBorder = when {
        segment.isStarred -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
        segment.tag.isNotEmpty() -> MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .bouncyClick(scaleDown = 0.985f, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = accentBg,
        border = if (hasAccent) BorderStroke(1.dp, accentBorder) else null
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = ClassroomRepository.formatTimestampOffset(segment.startTimeMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (segment.isRefined) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = "已精修",
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "精修",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    SheepTagBadge(tag = segment.tag)
                }

                if (segment.isStarred) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "重点句",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onToggleStar)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = segment.displayText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.5.sp,
                    lineHeight = 25.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DraftTranscriptCard(draftText: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = "实时草稿（待二遍定稿）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = draftText,
                style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CompactRecordingControlRow(
    isRecording: Boolean,
    isSpeechActive: Boolean,
    elapsedMs: Long,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PulsingStatusDot(
                color = if (isRecording && isSpeechActive) StatusConnected else if (isRecording) MaterialTheme.colorScheme.primary else StatusDisconnected,
                active = isRecording,
                size = 7.dp
            )
            Text(
                text = ClassroomRepository.formatDurationReadable(elapsedMs),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isRecording) "录音中" else "已暂停",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalIconButton(
                onClick = if (isRecording) onPause else onResume,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isRecording) "暂停" else "继续",
                    modifier = Modifier.size(18.dp)
                )
            }
            FilledTonalIconButton(
                onClick = onStop,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "结束课堂",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
            TextButton(
                onClick = onExpand,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "展开波形",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text("展开", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun RecordingControlBar(
    recordingState: RecordingState,
    isSessionEnded: Boolean,
    hasSegments: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit
) {
    AnimatedContent(
        targetState = recordingState,
        transitionSpec = {
            fadeIn(tween(180)) togetherWith fadeOut(tween(140))
        },
        label = "recordingControlBar"
    ) { state ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (state) {
                RecordingState.IDLE -> {
                    if (isSessionEnded && hasSegments) {
                        OutlinedButton(
                            onClick = onNewSession,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("新建课堂", maxLines = 1, softWrap = false)
                        }
                    }
                    Button(
                        onClick = onStart,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSessionEnded) "开始新课转写" else "开始远场转写", maxLines = 1, softWrap = false)
                    }
                }

                RecordingState.RECORDING -> {
                    FilledTonalButton(
                        onClick = onPause,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("暂停", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = onStop,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        PulsingStatusDot(
                            color = MaterialTheme.colorScheme.onError,
                            active = true,
                            size = 6.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("结束课堂", maxLines = 1, softWrap = false)
                    }
                }

                RecordingState.PAUSED -> {
                    Button(
                        onClick = onResume,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("继续转写", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onStop,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("结束课堂", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameSessionDialog(
    currentTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var titleText by remember(currentTitle) { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改课堂标题") },
        text = {
            OutlinedTextField(
                value = titleText,
                onValueChange = { titleText = it },
                singleLine = true,
                label = { Text("课程名称") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(titleText) },
                enabled = titleText.isNotBlank()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun QuickClassroomActionsBar(
    isGeneratingCatchup: Boolean,
    pendingQuickTag: String,
    lastSegmentTag: String,
    hasDraft: Boolean,
    onRequestCatchup: () -> Unit,
    onApplyQuickTag: (String) -> Unit
) {
    val activeTag = if (hasDraft) pendingQuickTag else lastSegmentTag
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = false,
            enabled = !isGeneratingCatchup,
            onClick = onRequestCatchup,
            leadingIcon = {
                if (isGeneratingCatchup) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            },
            label = { Text(if (isGeneratingCatchup) "总结中..." else "刚讲了啥") }
        )

        listOf(
            SegmentTag.EXAM to "🔥 考点",
            SegmentTag.HOMEWORK to "📝 作业",
            SegmentTag.CONFUSED to "❓ 没听懂"
        ).forEach { (tagVal, label) ->
            FilterChip(
                selected = activeTag == tagVal,
                onClick = { onApplyQuickTag(tagVal) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun CatchupSummaryBanner(
    points: List<String>,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(visible = points.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "走神速览 · 刚才讲了什么",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭速览",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                points.forEach { point ->
                    Text(
                        text = "• $point",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
