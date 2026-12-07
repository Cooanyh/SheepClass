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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sheepclass.app.RecordingState
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.TranscriptSegmentEntity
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
    onClearError: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var showHotwordSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var selectedSegment by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var autoScrollEnabled by remember { mutableStateOf(true) }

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
    LaunchedEffect(totalScrollItems, uiState.runtime.draftText) {
        if (autoScrollEnabled && totalScrollItems > 0) {
            listState.animateScrollToItem(totalScrollItems - 1)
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
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Column(
                        modifier = Modifier.clickable { showRenameDialog = true }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = uiState.runtime.sessionTitle.ifBlank { "绵羊课堂" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "修改课程标题",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        ConnectionStatusRow(
                            state = uiState.runtime.connectionState,
                            refiningCount = uiState.runtime.refiningCount
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showHotwordSheet = true }) {
                        if (uiState.hotwords.isNotEmpty()) {
                            BadgedBox(
                                badge = {
                                    Badge { Text("${uiState.hotwords.size}") }
                                }
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = "大纲与热词")
                            }
                        } else {
                            Icon(Icons.Rounded.Tune, contentDescription = "大纲与热词")
                        }
                    }
                    IconButton(onClick = onOpenHistory) {
                        Icon(Icons.Rounded.History, contentDescription = "历史课堂")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "设置")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AudioLevelWaveformBar(
                        audioLevel = uiState.audioLevel,
                        isRecording = uiState.runtime.isRecording,
                        isPaused = uiState.runtime.isPaused,
                        isSpeechActive = uiState.runtime.isSpeechActive,
                        elapsedMs = uiState.runtime.elapsedMs,
                        vadEnabled = uiState.settings.vadEnabled,
                        audioEffectStatus = uiState.runtime.audioEffectStatus
                    )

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

                if (uiState.segments.isEmpty() && uiState.runtime.draftText.isBlank()) {
                    EmptyClassroomPlaceholder(
                        hasCredentials = uiState.settings.hasValidAsrCredentials(),
                        hotwordCount = uiState.hotwords.size,
                        onOpenHotwords = { showHotwordSheet = true },
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    )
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
    state: AsrConnectionState,
    refiningCount: Int
) {
    val (dotColor, label) = when (state) {
        AsrConnectionState.CONNECTED -> StatusConnected to "火山 ASR 已连接"
        AsrConnectionState.CONNECTING -> StatusConnecting to "正在连接火山 ASR…"
        AsrConnectionState.RECONNECTING -> StatusConnecting to "断线自动重连中（音频已缓存）"
        AsrConnectionState.ERROR -> StatusError to "连接异常"
        AsrConnectionState.DISCONNECTED -> StatusDisconnected to "未连接"
    }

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

@Composable
private fun FinalTranscriptCard(
    segment: TranscriptSegmentEntity,
    onClick: () -> Unit,
    onToggleStar: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = if (segment.isStarred) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f))
        } else {
            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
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
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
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
                style = MaterialTheme.typography.bodyLarge,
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (recordingState) {
            RecordingState.IDLE -> {
                if (isSessionEnded && hasSegments) {
                    OutlinedButton(
                        onClick = onNewSession,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("新建课堂")
                    }
                }
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isSessionEnded) "开始新课转写" else "开始远场转写")
                }
            }

            RecordingState.RECORDING -> {
                FilledTonalButton(
                    onClick = onPause,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("暂停")
                }
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("结束课堂")
                }
            }

            RecordingState.PAUSED -> {
                Button(
                    onClick = onResume,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("继续转写")
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("结束课堂")
                }
            }
        }
    }
}

@Composable
private fun EmptyClassroomPlaceholder(
    hasCredentials: Boolean,
    hotwordCount: Int,
    onOpenHotwords: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(52.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "绵羊课堂 · 远场课堂转写",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "已就绪：VOICE_COMMUNICATION 波束成形 · 80Hz 高通去空调嗡鸣 · Silero VAD 320ms 预缓冲防吞字",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onOpenHotwords) {
                Text(if (hotwordCount > 0) "已导入 $hotwordCount 个热词" else "导入大纲/热词")
            }
            if (!hasCredentials) {
                Button(onClick = onOpenSettings) {
                    Text("配置 ASR 密钥")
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
