package com.sheepclass.app.ui.classroom

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sheepclass.app.llm.HotwordExtractor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HotwordContextSheet(
    initialOutline: String,
    initialHotwords: List<String>,
    onReadUri: suspend (Uri) -> String?,
    onExtractHotwords: (String) -> List<String>,
    onSave: (String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var outlineText by remember(initialOutline) { mutableStateOf(initialOutline) }
    var hotwords by remember(initialHotwords) { mutableStateOf(initialHotwords) }
    var customWordInput by remember { mutableStateOf("") }
    var statusTip by remember { mutableStateOf<String?>(null) }

    val txtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = onReadUri(uri)
                if (!content.isNullOrBlank()) {
                    outlineText = content
                    val extracted = onExtractHotwords(content)
                    hotwords = (hotwords + extracted).distinct().take(HotwordExtractor.MAX_RETURNED_TERMS)
                    statusTip = "已导入文件并提取 ${extracted.size} 个课程热词"
                } else {
                    statusTip = "无法读取所选文本文件内容"
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "本节课大纲与热词词库",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "开课前粘贴 PPT 摘要或导入 .txt 文件，自动提取专业词组并注入火山大模型识别热词与 LLM 校对上下文。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { txtPickerLauncher.launch(arrayOf("text/plain", "text/*")) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("导入 .txt", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = {
                        val extracted = onExtractHotwords(outlineText)
                        hotwords = (hotwords + extracted)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .take(HotwordExtractor.MAX_RETURNED_TERMS)
                        statusTip = if (extracted.isEmpty()) {
                            "未从当前文本中提取到新的 2~6 字中文专业词组"
                        } else {
                            "已提取 ${extracted.size} 个专业热词"
                        }
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                    enabled = outlineText.isNotBlank()
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("提取热词", maxLines = 1, softWrap = false)
                }
            }

            OutlinedTextField(
                value = outlineText,
                onValueChange = { outlineText = it },
                label = { Text("课程大纲 / 课件重点文本") },
                placeholder = { Text("粘贴老师发送的章节目录、专业术语列表或复习提纲…") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 200.dp),
                maxLines = 8
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = customWordInput,
                    onValueChange = { customWordInput = it },
                    label = { Text("手动添加热词") },
                    placeholder = { Text("如：反向传播、Transformer") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val word = customWordInput.trim()
                        if (word.isNotEmpty()) {
                            hotwords = (listOf(word) + hotwords)
                                .distinct()
                                .take(HotwordExtractor.MAX_RETURNED_TERMS)
                            customWordInput = ""
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "添加热词")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已选热词 (${hotwords.size} / ${HotwordExtractor.MAX_RETURNED_TERMS})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (hotwords.isNotEmpty()) {
                    OutlinedButton(onClick = { hotwords = emptyList() }) {
                        Text("清空")
                    }
                }
            }

            if (!statusTip.isNullOrBlank()) {
                Text(
                    text = statusTip!!,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (hotwords.isEmpty()) {
                Text(
                    text = "暂无热词，点击上方「提取热词」或手动输入添加。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    hotwords.forEach { word ->
                        InputChip(
                            selected = true,
                            onClick = { hotwords = hotwords.filterNot { it == word } },
                            label = { Text(word) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除 $word",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = {
                    onSave(outlineText, hotwords)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("保存并应用于本节课")
            }
        }
    }
}
