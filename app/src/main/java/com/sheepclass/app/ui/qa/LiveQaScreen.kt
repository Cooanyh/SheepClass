package com.sheepclass.app.ui.qa

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.SessionChatMessageEntity
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.ui.classroom.ClassroomUiState
import com.sheepclass.app.ui.components.SheepChatInputBar
import com.sheepclass.app.ui.components.SheepEmptyHero
import com.sheepclass.app.ui.components.SheepMascotState
import com.sheepclass.app.ui.components.SheepModelBadgePill
import com.sheepclass.app.ui.components.SheepRichText
import com.sheepclass.app.ui.components.SheepSegmentedControl
import com.sheepclass.app.ui.components.SheepSurfaceCard
import com.sheepclass.app.ui.components.SheepTopHeader
import com.sheepclass.app.ui.components.resolveClassroomMascotState
import com.sheepclass.app.ui.history.HistoryViewModel

@Composable
fun LiveQaScreen(
    classroomUiState: ClassroomUiState,
    historyViewModel: HistoryViewModel,
    bottomContentPadding: Dp = 90.dp,
    onRequestCatchup: () -> Unit,
    onDismissCatchup: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModelSwitcher: () -> Unit
) {
    val context = LocalContext.current
    val sessionId = classroomUiState.runtime.sessionId
    val questions = classroomUiState.teacherQuestions
    val chatMessages by remember(sessionId) {
        historyViewModel.observeChatMessages(sessionId)
    }.collectAsState(initial = emptyList())
    val isSendingChat by historyViewModel.isSendingChat.collectAsState()
    val aiStatusMessage by historyViewModel.aiStatusMessage.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomContentPadding)
    ) {
        SheepTopHeader(
            title = "课堂问答",
            subtitle = "当前课堂已捕获 ${questions.size} 个老师提问"
        ) {
            SheepModelBadgePill(
                label = classroomUiState.settings.activeLlmBadgeLabel(),
                configured = classroomUiState.settings.hasValidLlmCredentials(),
                onClick = onOpenModelSwitcher
            )
        }

        Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            SheepSegmentedControl(
                items = listOf("老师提问 (${questions.size})", "课中问 AI"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it }
            )
        }

        if (!aiStatusMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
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
                    TextButton(onClick = historyViewModel::clearAiStatusMessage) {
                        Text("知道了")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        val mascotState = remember(classroomUiState.runtime, classroomUiState.segments.isNotEmpty(), isSendingChat) {
            resolveClassroomMascotState(
                runtime = classroomUiState.runtime,
                hasSegments = classroomUiState.segments.isNotEmpty(),
                isChatThinking = isSendingChat
            )
        }

        when (selectedTab) {
            0 -> TeacherQuestionsFeed(
                questions = questions,
                catchupPoints = classroomUiState.runtime.catchupPoints,
                isGeneratingCatchup = classroomUiState.runtime.isGeneratingCatchup,
                hasTranscript = classroomUiState.segments.isNotEmpty() || classroomUiState.runtime.draftText.isNotBlank(),
                hasLlmKey = classroomUiState.settings.hasValidLlmCredentials(),
                mascotState = mascotState,
                audioLevel = classroomUiState.audioLevel,
                onRequestCatchup = onRequestCatchup,
                onDismissCatchup = onDismissCatchup,
                onCopyAnswer = { text ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("SheepClassQA", text))
                    Toast.makeText(context, "已复制答案", Toast.LENGTH_SHORT).show()
                },
                onOpenSettings = onOpenSettings
            )

            1 -> LiveCourseChatPane(
                messages = chatMessages,
                isSending = isSendingChat,
                hasContent = classroomUiState.segments.isNotEmpty(),
                mascotState = mascotState,
                audioLevel = classroomUiState.audioLevel,
                onSendQuestion = { q ->
                    if (sessionId > 0L) {
                        historyViewModel.sendChatMessage(sessionId, q)
                    }
                },
                onClearChat = {
                    if (sessionId > 0L) {
                        historyViewModel.clearChat(sessionId)
                    }
                }
            )
        }
    }
}

@Composable
private fun TeacherQuestionsFeed(
    questions: List<TeacherQuestionEntity>,
    catchupPoints: List<String>,
    isGeneratingCatchup: Boolean,
    hasTranscript: Boolean,
    hasLlmKey: Boolean,
    mascotState: SheepMascotState,
    audioLevel: Float,
    onRequestCatchup: () -> Unit,
    onDismissCatchup: () -> Unit,
    onCopyAnswer: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "catchup_card") {
            SheepSurfaceCard(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "走神速览 · 刚才讲了啥",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (catchupPoints.isNotEmpty()) {
                            TextButton(
                                onClick = onDismissCatchup,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("收起", maxLines = 1, softWrap = false)
                            }
                        }
                        TextButton(
                            enabled = hasTranscript && !isGeneratingCatchup,
                            onClick = onRequestCatchup,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            if (isGeneratingCatchup) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("总结中", maxLines = 1, softWrap = false)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (catchupPoints.isEmpty()) "生成速览" else "刷新",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                if (catchupPoints.isEmpty()) {
                    Text(
                        text = if (hasTranscript) {
                            "点击「生成速览」，AI 会浓缩最近 12 句课堂内容为 3 条极简要点。"
                        } else {
                            "开始录音并识别出课堂字幕后，可随时点击这里快速接上老师思路。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    catchupPoints.forEach { pt ->
                        Text(
                            text = "• $pt",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (questions.isEmpty()) {
            item(key = "empty_questions") {
                SheepEmptyHero(
                    title = "暂未捕获到老师提问",
                    subtitle = if (hasLlmKey) {
                        "开始上课录音后，只要老师提出学科问题，系统会自动识别并在顶部弹出救场秒答；所有历史提问都会永久保留在这里方便翻看。"
                    } else {
                        "请先在设置中填入 AI 助教密钥，即可开启自动识别老师提问与秒答救场。"
                    },
                    primaryActionLabel = if (!hasLlmKey) "去设置填入密钥" else null,
                    mascotState = mascotState,
                    audioLevel = audioLevel,
                    onPrimaryAction = if (!hasLlmKey) onOpenSettings else null
                )
            }
        } else {
            items(questions, key = { it.id }) { q ->
                TeacherQuestionHistoryCard(
                    question = q,
                    onCopy = onCopyAnswer
                )
            }
        }
    }
}

@Composable
private fun TeacherQuestionHistoryCard(
    question: TeacherQuestionEntity,
    onCopy: (String) -> Unit
) {
    var expanded by remember(question.id) { mutableStateOf(false) }
    SheepSurfaceCard(
        onClick = {
            if (question.detailedAnswer.isNotBlank()) {
                expanded = !expanded
            }
        }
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
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = ClassroomRepository.formatTimestampOffset(question.timestampMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onCopy("${question.questionText}\n${question.shortAnswer}") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制答案",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (question.detailedAnswer.isNotBlank()) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起详答" else "展开详答",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Text(
            text = "问：${question.questionText}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = question.shortAnswer,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            lineHeight = 23.sp,
            color = MaterialTheme.colorScheme.onSurface
        )

        AnimatedVisibility(
            visible = expanded && question.detailedAnswer.isNotBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    SheepRichText(markdown = question.detailedAnswer)
                }
            }
        }
    }
}

@Composable
private fun LiveCourseChatPane(
    messages: List<SessionChatMessageEntity>,
    isSending: Boolean,
    hasContent: Boolean,
    mascotState: SheepMascotState,
    audioLevel: Float,
    onSendQuestion: (String) -> Unit,
    onClearChat: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val quickPrompts = remember {
        listOf(
            "用大白话解释刚才讲的概念",
            "把刚才的内容总结成 3 条要点",
            "这部分知识点可能怎么考？"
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
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickPrompts.forEach { prompt ->
                FilterChip(
                    selected = false,
                    enabled = hasContent && !isSending,
                    onClick = { onSendQuestion(prompt) },
                    shape = CircleShape,
                    label = { Text(prompt) }
                )
            }
            if (messages.isNotEmpty()) {
                FilterChip(
                    selected = false,
                    onClick = onClearChat,
                    shape = CircleShape,
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("清空") }
                )
            }
        }

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                SheepEmptyHero(
                    title = "课中随时向 AI 助教提问",
                    subtitle = if (hasContent) {
                        "AI 会结合当前这节课的实时实录和大纲回答你，不用等下课。"
                    } else {
                        "开始录音并识别出课堂内容后，就可以在这里随时追问老师刚才讲的知识点。"
                    },
                    mascotState = mascotState,
                    audioLevel = audioLevel
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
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
                                MaterialTheme.colorScheme.surface
                            },
                            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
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
                    item(key = "sending") {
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
            placeholder = "有哪里没听懂？直接问我…",
            canSend = hasContent,
            isSending = isSending,
            onSend = {
                val q = inputText
                inputText = ""
                onSendQuestion(q)
            }
        )
    }
}
