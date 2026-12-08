package com.sheepclass.app.ui.history

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.SessionSummaryRow
import com.sheepclass.app.ui.components.PulsingStatusDot
import com.sheepclass.app.ui.components.SheepEmptyHero
import com.sheepclass.app.ui.components.SheepSurfaceCard
import com.sheepclass.app.ui.components.SheepTopHeader
import com.sheepclass.app.ui.theme.StatusConnected
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    activeRecordingSessionId: Long,
    isCurrentlyRecording: Boolean,
    showBackButton: Boolean = false,
    bottomContentPadding: Dp = 90.dp,
    onOpenSessionDetail: (Long) -> Unit,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val query by viewModel.searchQuery.collectAsState()
    val sessions by viewModel.sessions.collectAsState()

    var pendingDelete by remember { mutableStateOf<SessionSummaryRow?>(null) }
    var pendingMarkdownContent by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val content = pendingMarkdownContent
        pendingMarkdownContent = null
        if (uri != null && content != null) {
            scope.launch {
                val ok = viewModel.writeMarkdownToUri(context.contentResolver, uri, content)
                Toast.makeText(
                    context,
                    if (ok) "已导出 Markdown 笔记" else "导出文件失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Scaffold(
        modifier = Modifier.padding(bottom = if (showBackButton) 0.dp else bottomContentPadding),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (showBackButton) {
                TopAppBar(
                    title = { Text("历史课堂记录") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                        }
                    }
                )
            } else {
                SheepTopHeader(
                    title = "课堂笔记",
                    subtitle = "共 ${sessions.size} 节课堂记录"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("搜索课程名、大纲或字幕内容…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除搜索")
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            )

            if (sessions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SheepEmptyHero(
                        title = if (query.isBlank()) "还没有课堂笔记" else "未找到相关课堂",
                        subtitle = if (query.isBlank()) {
                            "回到「课堂」开始一次录音，结束后会自动为你整理全文、汇报与思维导图。"
                        } else {
                            "没有找到包含“$query”的课堂记录，试试换个关键词。"
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items = sessions, key = { it.id }) { item ->
                        val isActiveSession = isCurrentlyRecording && item.id == activeRecordingSessionId
                        SessionHistoryCard(
                            item = item,
                            isActiveRecording = isActiveSession,
                            onClick = { onOpenSessionDetail(item.id) },
                            modifier = Modifier.animateItem(),
                            onExportMarkdown = {
                                scope.launch {
                                    val pair = viewModel.buildMarkdownForSession(item.id)
                                    if (pair != null) {
                                        pendingMarkdownContent = pair.second
                                        exportLauncher.launch(pair.first)
                                    }
                                }
                            },
                            onShareMarkdown = {
                                scope.launch {
                                    val pair = viewModel.buildMarkdownForSession(item.id)
                                    if (pair != null) {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, item.title)
                                            putExtra(Intent.EXTRA_TEXT, pair.second)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "分享课堂 Markdown"))
                                    }
                                }
                            },
                            onDelete = {
                                if (isActiveSession) {
                                    Toast.makeText(context, "当前正在录音的课堂无法删除", Toast.LENGTH_SHORT).show()
                                } else {
                                    pendingDelete = item
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除课堂记录") },
            text = { Text("确定删除「${target.title}」及其全部 ${target.segmentCount} 条字幕？该操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSession(target.id)
                        pendingDelete = null
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SessionHistoryCard(
    item: SessionSummaryRow,
    isActiveRecording: Boolean,
    onClick: () -> Unit,
    onExportMarkdown: () -> Unit,
    onShareMarkdown: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    SheepSurfaceCard(
        modifier = modifier,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isActiveRecording) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PulsingStatusDot(color = StatusConnected, active = true, size = 6.dp)
                    Text(
                        text = "录制中",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusConnected
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = dateFmt.format(Date(item.createdAt)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "时长 ${ClassroomRepository.formatDurationReadable(item.durationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${item.segmentCount} 句",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.starredCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "${item.starredCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        if (!item.previewText.isNullOrBlank()) {
            Text(
                text = item.previewText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(onClick = onExportMarkdown, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Download, contentDescription = "导出 Markdown", modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onShareMarkdown, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = "分享 Markdown", modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "删除",
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
            }
        }
    }
}
