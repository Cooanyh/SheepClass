package com.sheepclass.app.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.SegmentTag
import com.sheepclass.app.data.db.SessionChatMessageEntity
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.ui.classroom.SegmentDetailDialog
import com.sheepclass.app.ui.components.SheepChatInputBar
import com.sheepclass.app.ui.components.SheepExpandableSection
import com.sheepclass.app.ui.components.SheepModelBadgePill
import com.sheepclass.app.ui.components.SheepSearchBar
import com.sheepclass.app.ui.components.SheepRichText
import com.sheepclass.app.ui.components.SheepSurfaceCard
import com.sheepclass.app.ui.components.bouncyClick
import com.sheepclass.app.ui.theme.TagConfusedColor
import com.sheepclass.app.ui.theme.TagExamColor
import com.sheepclass.app.ui.theme.TagHomeworkColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    sessionId: Long,
    viewModel: HistoryViewModel,
    activeModelBadge: String = "",
    hasValidModelCredentials: Boolean = false,
    onOpenModelSwitcher: (() -> Unit)? = null,
    onResumeRecordingSession: ((Long) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val session by remember(sessionId) { viewModel.observeSession(sessionId) }.collectAsState(initial = null)
    val segments by remember(sessionId) { viewModel.observeSegments(sessionId) }.collectAsState(initial = emptyList())
    val teacherQuestions by remember(sessionId) { viewModel.observeTeacherQuestions(sessionId) }
        .collectAsState(initial = emptyList())
    val chatMessages by remember(sessionId) { viewModel.observeChatMessages(sessionId) }
        .collectAsState(initial = emptyList())

    val isGenerating by viewModel.isGeneratingArtifacts.collectAsState()
    val isGeneratingFlashcards by viewModel.isGeneratingFlashcards.collectAsState()
    val isSendingChat by viewModel.isSendingChat.collectAsState()
    val aiStatusMessage by viewModel.aiStatusMessage.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var filterText by remember { mutableStateOf("") }
    var onlyStarred by remember { mutableStateOf(false) }
    var selectedTagFilter by remember { mutableStateOf(SegmentTag.NONE) }
    var showPolishedFullText by remember { mutableStateOf(true) }
    var selectedSegment by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var pendingExportMarkdown by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val content = pendingExportMarkdown
        pendingExportMarkdown = null
        if (uri != null && content != null) {
            scope.launch {
                val ok = viewModel.writeMarkdownToUri(context.contentResolver, uri, content)
                Toast.makeText(
                    context,
                    if (ok) "已导出 Markdown 笔记" else "导出失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val displayedSegments = remember(segments, filterText, onlyStarred, selectedTagFilter) {
        segments.filter { seg ->
            val matchStar = !onlyStarred || seg.isStarred
            val matchTag = selectedTagFilter.isEmpty() || seg.tag == selectedTagFilter
            val q = filterText.trim()
            val matchQuery = q.isEmpty() ||
                seg.rawText.contains(q, ignoreCase = true) ||
                (seg.refinedText?.contains(q, ignoreCase = true) == true)
            matchStar && matchTag && matchQuery
        }
    }
    val confusedSegments = remember(segments) {
        segments.filter { it.tag == SegmentTag.CONFUSED }
    }

    val mindMapNode = remember(session?.mindMapJson) {
        session?.mindMapJson?.let { viewModel.parseMindMap(it) }
    }
    val flashcards = remember(session?.flashcardsJson) {
        session?.flashcardsJson?.let { viewModel.parseFlashcards(it) } ?: emptyList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = session?.title ?: "课堂整理中心",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (onOpenModelSwitcher != null && activeModelBadge.isNotBlank()) {
                        SheepModelBadgePill(
                            label = activeModelBadge,
                            configured = hasValidModelCredentials,
                            onClick = onOpenModelSwitcher,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    if (onResumeRecordingSession != null) {
                        IconButton(onClick = { onResumeRecordingSession(sessionId) }) {
                            Icon(Icons.Rounded.Mic, contentDescription = "继续在这节课后追加录音")
                        }
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val pair = viewModel.buildMarkdownForSession(sessionId) ?: return@launch
                                pendingExportMarkdown = pair.second
                                exportLauncher.launch(pair.first)
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "导出 Markdown")
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val pair = viewModel.buildMarkdownForSession(sessionId) ?: return@launch
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, pair.first.removeSuffix(".md"))
                                    putExtra(Intent.EXTRA_TEXT, pair.second)
                                }
                                context.startActivity(Intent.createChooser(intent, "分享课堂笔记"))
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "分享")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!aiStatusMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = aiStatusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::clearAiStatusMessage) {
                            Text("知道了")
                        }
                    }
                }
            }

            val tabs = listOf("全文实录", "课堂汇报", "思维导图", "复习闪卡", "AI 问答")
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) }
                    )
                }
            }

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                },
                label = "detailTabTransition"
            ) { tab ->
                when (tab) {
                    0 -> TranscriptAndPolishedTab(
                        segments = displayedSegments,
                        hasAnySegments = segments.isNotEmpty(),
                        polishedFullText = session?.polishedFullText.orEmpty(),
                        hasClassReport = !session?.classReportMarkdown.isNullOrBlank(),
                        hasMindMap = mindMapNode != null,
                        teacherQuestions = teacherQuestions,
                        showPolishedFullText = showPolishedFullText,
                        onTogglePolishedMode = { showPolishedFullText = it },
                        filterText = filterText,
                        onFilterTextChange = { filterText = it },
                        onlyStarred = onlyStarred,
                        onToggleOnlyStarred = { onlyStarred = !onlyStarred },
                        selectedTagFilter = selectedTagFilter,
                        onSelectTagFilter = { selectedTagFilter = it },
                        confusedCount = confusedSegments.size,
                        onAskAiAboutConfused = {
                            val excerpt = confusedSegments.take(6).joinToString("\n") { "- ${it.displayText}" }
                            selectedTab = 4
                            viewModel.sendChatMessage(
                                sessionId,
                                "我在课堂上标记了以下 ${confusedSegments.size} 处没听懂的内容，请用通俗易懂的语言和例子帮我逐一讲清楚：\n$excerpt"
                            )
                        },
                        isGenerating = isGenerating,
                        onGenerateAll = { viewModel.generatePostClassArtifacts(sessionId) },
                        onSelectSegment = { selectedSegment = it },
                        onToggleStar = viewModel::toggleStar
                    )

                    1 -> ClassReportTab(
                        reportMarkdown = session?.classReportMarkdown.orEmpty(),
                        hasAnySegments = segments.isNotEmpty(),
                        isGenerating = isGenerating,
                        onGenerate = { viewModel.generatePostClassArtifacts(sessionId) },
                        onCopyReport = { text ->
                            copyTextToClipboard(context, text)
                            Toast.makeText(context, "已复制课堂汇报", Toast.LENGTH_SHORT).show()
                        }
                    )

                    2 -> {
                        if (mindMapNode != null) {
                            MindMapSection(
                                rootNode = mindMapNode,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            EmptyAiArtifactPlaceholder(
                                title = "尚未生成课堂思维导图",
                                description = "AI 将根据本节课的真实实录提炼中心主题与多级知识点分支，支持双指缩放与拖拽浏览。",
                                buttonLabel = "立即生成全文、汇报与思维导图",
                                isGenerating = isGenerating,
                                enabled = segments.isNotEmpty(),
                                onGenerate = { viewModel.generatePostClassArtifacts(sessionId) }
                            )
                        }
                    }

                    3 -> FlashcardsTab(
                        flashcards = flashcards,
                        hasSegments = segments.isNotEmpty(),
                        isGenerating = isGeneratingFlashcards,
                        onGenerate = { viewModel.generateFlashcards(sessionId) }
                    )

                    4 -> CourseAiChatTab(
                        messages = chatMessages,
                        isSending = isSendingChat,
                        hasContent = segments.isNotEmpty(),
                        onSendQuestion = { q -> viewModel.sendChatMessage(sessionId, q) },
                        onClearChat = { viewModel.clearChat(sessionId) }
                    )
                }
            }
        }
    }

    selectedSegment?.let { seg ->
        SegmentDetailDialog(
            segment = seg,
            onDismiss = { selectedSegment = null },
            onToggleStar = {
                viewModel.toggleStar(seg)
                selectedSegment = seg.copy(isStarred = !seg.isStarred)
            },
            onUpdateTag = { newTag ->
                viewModel.updateSegmentTag(seg.id, newTag)
                selectedSegment = seg.copy(tag = newTag)
            },
            onCopy = { text ->
                copyTextToClipboard(context, text)
                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
            },
            onUpdateText = { newText ->
                viewModel.updateSegmentText(seg.id, newText)
                selectedSegment = seg.copy(refinedText = newText, isRefined = true)
            },
            onAskAi = { text ->
                selectedTab = 4
                viewModel.sendChatMessage(
                    sessionId,
                    "请结合本节课内容，帮我详细解释这句话：\n「$text」"
                )
            },
            onDelete = {
                viewModel.deleteSegment(seg.id)
                selectedSegment = null
            }
        )
    }
}

@Composable
private fun TranscriptAndPolishedTab(
    segments: List<TranscriptSegmentEntity>,
    hasAnySegments: Boolean,
    polishedFullText: String,
    hasClassReport: Boolean,
    hasMindMap: Boolean,
    teacherQuestions: List<TeacherQuestionEntity>,
    showPolishedFullText: Boolean,
    onTogglePolishedMode: (Boolean) -> Unit,
    filterText: String,
    onFilterTextChange: (String) -> Unit,
    onlyStarred: Boolean,
    onToggleOnlyStarred: () -> Unit,
    selectedTagFilter: String,
    onSelectTagFilter: (String) -> Unit,
    confusedCount: Int,
    onAskAiAboutConfused: () -> Unit,
    isGenerating: Boolean,
    onGenerateAll: () -> Unit,
    onSelectSegment: (TranscriptSegmentEntity) -> Unit,
    onToggleStar: (TranscriptSegmentEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (hasAnySegments && polishedFullText.isBlank()) {
            val hasPartialArtifacts = hasClassReport || hasMindMap
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = when {
                            isGenerating -> "正在整理全文、课堂汇报与思维导图…"
                            hasPartialArtifacts -> "汇报/导图已生成，整理全文暂未生成"
                            else -> "一键生成整理全文、课堂汇报与思维导图"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (isGenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Button(
                            onClick = onGenerateAll,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(if (hasPartialArtifacts) "补全全文" else "立即整理", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        if (polishedFullText.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = showPolishedFullText,
                    onClick = { onTogglePolishedMode(true) },
                    label = { Text("整理全文") }
                )
                FilterChip(
                    selected = !showPolishedFullText,
                    onClick = { onTogglePolishedMode(false) },
                    label = { Text("原声逐句 (${segments.size})") }
                )
            }
        }

        if (teacherQuestions.isNotEmpty()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SheepExpandableSection(
                    title = "⚡ 本课捕获老师提问 (${teacherQuestions.size})",
                    subtitle = "点击展开查看课堂问题与秒答记录"
                ) {
                    teacherQuestions.forEach { q ->
                        SheepSurfaceCard(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
                        ) {
                            Text(
                                text = "[${ClassroomRepository.formatTimestampOffset(q.timestampMs)}] 问：${q.questionText}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "答：${q.shortAnswer}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (q.detailedAnswer.isNotBlank()) {
                                SheepRichText(markdown = q.detailedAnswer)
                            }
                        }
                    }
                }
            }
        }

        if (polishedFullText.isNotBlank() && showPolishedFullText) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SheepSurfaceCard {
                    SheepRichText(markdown = polishedFullText)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SheepSearchBar(
                    value = filterText,
                    onValueChange = onFilterTextChange,
                    placeholder = "在当前课堂实录中搜索…"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !onlyStarred && selectedTagFilter.isEmpty(),
                        onClick = {
                            if (onlyStarred) onToggleOnlyStarred()
                            onSelectTagFilter(SegmentTag.NONE)
                        },
                        label = { Text("全部 (${segments.size})") }
                    )
                    listOf(
                        SegmentTag.EXAM to "🔥 考点",
                        SegmentTag.HOMEWORK to "📝 作业",
                        SegmentTag.CONFUSED to "❓ 没听懂"
                    ).forEach { (tagVal, label) ->
                        FilterChip(
                            selected = selectedTagFilter == tagVal,
                            onClick = {
                                onSelectTagFilter(if (selectedTagFilter == tagVal) SegmentTag.NONE else tagVal)
                            },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = onlyStarred,
                        onClick = onToggleOnlyStarred,
                        label = { Text("⭐ 重点") }
                    )
                }
                if (confusedCount > 0) {
                    Surface(
                        color = TagConfusedColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onAskAiAboutConfused)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = TagConfusedColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "一键让 AI 助教细讲没听懂的内容 ($confusedCount 处) →",
                                style = MaterialTheme.typography.labelLarge,
                                color = TagConfusedColor
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(segments, key = { it.id }) { segment ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .bouncyClick(scaleDown = 0.985f) { onSelectSegment(segment) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = ClassroomRepository.formatTimestampOffset(segment.startTimeMs),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (segment.isRefined) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.AutoFixHigh,
                                            contentDescription = "已精修",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "已精修",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (segment.tag.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val tagColor = when (segment.tag) {
                                            SegmentTag.EXAM -> TagExamColor
                                            SegmentTag.HOMEWORK -> TagHomeworkColor
                                            SegmentTag.CONFUSED -> TagConfusedColor
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                        Text(
                                            text = SegmentTag.displayLabel(segment.tag),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tagColor
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onToggleStar(segment) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (segment.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "标记重点",
                                        tint = if (segment.isStarred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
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
            }
        }
    }
}

@Composable
private fun ClassReportTab(
    reportMarkdown: String,
    hasAnySegments: Boolean,
    isGenerating: Boolean,
    onGenerate: () -> Unit,
    onCopyReport: (String) -> Unit
) {
    if (reportMarkdown.isBlank()) {
        EmptyAiArtifactPlaceholder(
            title = "尚未生成课堂汇报",
            description = "AI 将为你提炼本节课的核心主旨、重点知识清单、作业/考点提醒与关键术语。",
            buttonLabel = "立即生成课堂汇报",
            isGenerating = isGenerating,
            enabled = hasAnySegments,
            onGenerate = onGenerate
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onCopyReport(reportMarkdown) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("复制汇报", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onGenerate,
                    enabled = !isGenerating,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isGenerating) "生成中..." else "重新整理", maxLines = 1, softWrap = false)
                }
            }

            SheepSurfaceCard {
                SheepRichText(markdown = reportMarkdown)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CourseAiChatTab(
    messages: List<SessionChatMessageEntity>,
    isSending: Boolean,
    hasContent: Boolean,
    onSendQuestion: (String) -> Unit,
    onClearChat: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val quickPrompts = remember {
        listOf(
            "帮我出 3 道本课自测题并附答案",
            "用大白话重讲今天最难的概念",
            "老师今天提到了哪些作业或考点？",
            "帮我梳理核心公式或术语对比"
        )
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickPrompts.forEach { prompt ->
                FilterChip(
                    selected = false,
                    enabled = hasContent && !isSending,
                    onClick = { onSendQuestion(prompt) },
                    label = { Text(prompt) }
                )
            }
            if (messages.isNotEmpty()) {
                FilterChip(
                    selected = false,
                    onClick = onClearChat,
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("清空对话") }
                )
            }
        }

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "基于本节课内容的专属 AI 助教",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (hasContent) {
                            "你可以点击上方快捷提问，或输入任何关于这节课的问题"
                        } else {
                            "当前课堂暂无录音内容，录制后即可开始课程问答"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isUser) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            },
                            modifier = Modifier.widthIn(max = 310.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                if (isUser) {
                                    Text(
                                        text = msg.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    SheepRichText(markdown = msg.content)
                                }
                            }
                        }
                    }
                }
                if (isSending) {
                    item(key = "typing") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(4.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                text = "AI 助教正在结合课堂内容思考...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        SheepChatInputBar(
            value = inputText,
            onValueChange = { inputText = it },
            placeholder = "针对这节课提问…",
            canSend = hasContent,
            isSending = isSending,
            onSend = {
                val q = inputText
                inputText = ""
                onSendQuestion(q)
            },
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
private fun EmptyAiArtifactPlaceholder(
    title: String,
    description: String,
    buttonLabel: String,
    isGenerating: Boolean,
    enabled: Boolean,
    onGenerate: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        SheepSurfaceCard {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onGenerate,
                enabled = enabled && !isGenerating,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("AI 正在整理中...")
                } else {
                    Text(buttonLabel)
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("SheepClass", text))
}
