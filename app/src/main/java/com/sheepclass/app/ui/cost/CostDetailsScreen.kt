package com.sheepclass.app.ui.cost

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.CostCategory
import com.sheepclass.app.data.CostPricingCalculator
import com.sheepclass.app.data.db.UsageCostRecordEntity
import com.sheepclass.app.ui.components.SheepEmptyHero
import com.sheepclass.app.ui.components.SheepSectionHeader
import com.sheepclass.app.ui.components.SheepSegmentedControl
import com.sheepclass.app.ui.components.SheepSurfaceCard
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostDetailsScreen(
    viewModel: CostViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val pricingFetchState by viewModel.pricingFetchState.collectAsState()
    var showPricingSheet by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val ranges = CostTimeRange.entries

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("费用与用量详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { showPricingSheet = true },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("单价设置", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    }
                    if (uiState.filteredRecords.isNotEmpty() || uiState.allTimeCostCny > 0.0) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = "清空记录",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "range_selector") {
                SheepSegmentedControl(
                    items = ranges.map { it.label },
                    selectedIndex = ranges.indexOf(uiState.selectedRange).coerceAtLeast(0),
                    onSelect = { idx -> viewModel.selectRange(ranges[idx]) }
                )
            }

            item(key = "hero_cost") {
                SheepSurfaceCard(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${uiState.selectedRange.label}预估花费",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "累计 ${CostPricingCalculator.formatCny(uiState.allTimeCostCny)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = CostPricingCalculator.formatCny(uiState.totalCostCny),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        UsageMetricItem(
                            label = "转写时长",
                            value = ClassroomRepository.formatDurationReadable(uiState.totalAudioMs),
                            modifier = Modifier.weight(1f)
                        )
                        UsageMetricItem(
                            label = "输入 Token",
                            value = CostPricingCalculator.formatTokenCount(uiState.totalInputTokens),
                            modifier = Modifier.weight(1f)
                        )
                        UsageMetricItem(
                            label = "输出 Token",
                            value = CostPricingCalculator.formatTokenCount(uiState.totalOutputTokens),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (uiState.filteredRecords.isEmpty()) {
                item(key = "empty_cost") {
                    SheepEmptyHero(
                        title = "当前时间段暂无消费记录",
                        subtitle = "开始课堂录音或使用 AI 精修、提问雷达、总结与问答后，会自动在此精确统计费用与用量。"
                    )
                }
            } else {
                item(key = "category_header") {
                    SheepSectionHeader(
                        title = "按功能模块分布",
                        icon = Icons.Rounded.Payments
                    )
                }

                item(key = "category_card") {
                    val palette = listOf(
                        Color(0xFF0EA5E9),
                        Color(0xFF10B981),
                        Color(0xFFF59E0B),
                        Color(0xFF8B5CF6),
                        Color(0xFFEC4899),
                        Color(0xFF14B8A6),
                        Color(0xFF6366F1)
                    )
                    SheepSurfaceCard {
                        uiState.categoryBreakdowns.forEachIndexed { idx, item ->
                            val barColor = palette[idx % palette.size]
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${item.label} (${item.count} 次)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${CostPricingCalculator.formatCny(item.costCny)} · ${(item.ratio * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { item.ratio.coerceAtLeast(0.02f) },
                                    color = barColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }
                }

                item(key = "model_header") {
                    SheepSectionHeader(
                        title = "按模型分布",
                        icon = Icons.Rounded.AutoAwesome
                    )
                }

                item(key = "model_card") {
                    SheepSurfaceCard {
                        uiState.modelBreakdowns.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = item.modelName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val detailText = if (item.audioDurationMs > 0L) {
                                        "${item.callCount} 次 · 时长 ${ClassroomRepository.formatDurationReadable(item.audioDurationMs)}"
                                    } else {
                                        "${item.callCount} 次 · 入 ${CostPricingCalculator.formatTokenCount(item.inputTokens)} / 出 ${CostPricingCalculator.formatTokenCount(item.outputTokens)}"
                                    }
                                    Text(
                                        text = detailText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = CostPricingCalculator.formatCny(item.costCny),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                item(key = "records_header") {
                    SheepSectionHeader(
                        title = "消费明细 (${uiState.filteredRecords.size} · 自动保留最近 ${ClassroomRepository.MAX_USAGE_COST_RECORDS} 条)",
                        icon = Icons.Rounded.GraphicEq
                    )
                }

                items(items = uiState.filteredRecords.take(80), key = { it.id }) { record ->
                    UsageRecordCard(record = record)
                }
            }
        }
    }

    if (showPricingSheet) {
        CostPricingSheet(
            asrLabel = "${uiState.settings.asrEngineType.shortName} · ${uiState.settings.activeAsrModelLabel()}",
            activeModelLabel = uiState.settings.activeLlmBadgeLabel(),
            refineModelLabel = if (uiState.settings.refineLlmSeparate) uiState.settings.activeRefineLlmBadgeLabel() else null,
            asrPrice = uiState.settings.effectiveAsrPricePerMinuteCny(),
            llmInPrice = uiState.settings.llmInputPricePerMillionCny,
            llmOutPrice = uiState.settings.llmOutputPricePerMillionCny,
            refineInPrice = uiState.settings.refineLlmInputPricePerMillionCny,
            refineOutPrice = uiState.settings.refineLlmOutputPricePerMillionCny,
            fetchState = pricingFetchState,
            onFetchOnlinePricing = { onApplied -> viewModel.fetchOnlinePricing(onApplied) },
            onSave = { asr, llmIn, llmOut, refIn, refOut ->
                viewModel.updatePricing(asr, llmIn, llmOut, refIn, refOut)
                Toast.makeText(context, "计费单价已保存（后续调用按新单价计算）", Toast.LENGTH_SHORT).show()
                viewModel.clearPricingFetchState()
                showPricingSheet = false
            },
            onDismiss = {
                viewModel.clearPricingFetchState()
                showPricingSheet = false
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空费用明细？") },
            text = { Text("确定删除全部已记录的花费与用量明细？此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllRecords()
                        showClearConfirm = false
                        Toast.makeText(context, "已清空费用明细", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun UsageMetricItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun UsageRecordCard(record: UsageCostRecordEntity) {
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    SheepSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                ) {
                    Text(
                        text = CostCategory.displayName(record.category),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = record.modelName.ifBlank { record.providerId },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = CostPricingCalculator.formatCny(record.costCny),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val usageDetail = if (record.category == CostCategory.ASR) {
                "收音时长 ${ClassroomRepository.formatDurationReadable(record.audioDurationMs)}"
            } else {
                "输入 ${CostPricingCalculator.formatTokenCount(record.inputTokens)} · 输出 ${CostPricingCalculator.formatTokenCount(record.outputTokens)} Token"
            }
            Text(
                text = usageDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = timeFmt.format(Date(record.createdAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CostPricingSheet(
    asrLabel: String,
    activeModelLabel: String,
    refineModelLabel: String?,
    asrPrice: Float,
    llmInPrice: Float,
    llmOutPrice: Float,
    refineInPrice: Float,
    refineOutPrice: Float,
    fetchState: OnlinePricingFetchState,
    onFetchOnlinePricing: ((Float, Float, Float, Float?, Float?) -> Unit) -> Unit,
    onSave: (Float, Float, Float, Float?, Float?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var asrText by remember(asrPrice) { mutableStateOf(asrPrice.toString()) }
    var llmInText by remember(llmInPrice) { mutableStateOf(llmInPrice.toString()) }
    var llmOutText by remember(llmOutPrice) { mutableStateOf(llmOutPrice.toString()) }
    var refineInText by remember(refineInPrice) { mutableStateOf(refineInPrice.toString()) }
    var refineOutText by remember(refineOutPrice) { mutableStateOf(refineOutPrice.toString()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "计费单价设置",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "按你实际购买的套餐或 API 价格自定义",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        onFetchOnlinePricing { asrCny, inCny, outCny, refInCny, refOutCny ->
                            asrText = asrCny.toString()
                            llmInText = inCny.toString()
                            llmOutText = outCny.toString()
                            if (refInCny != null) refineInText = refInCny.toString()
                            if (refOutCny != null) refineOutText = refOutCny.toString()
                        }
                    },
                    enabled = !fetchState.isFetching,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (fetchState.isFetching) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (fetchState.isFetching) "正在联网同步各引擎与模型单价…" else "联网自动同步当前引擎与模型单价",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!fetchState.message.isNullOrBlank()) {
                    val tint = if (fetchState.isError) StatusError else StatusConnected
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = tint.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = fetchState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = tint,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = asrText,
                    onValueChange = { asrText = it },
                    label = { Text("语音转写单价 ($asrLabel · 元/分钟)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = llmInText,
                    onValueChange = { llmInText = it },
                    label = { Text("AI 助教输入 ($activeModelLabel · 元/百万 Tokens)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = llmOutText,
                    onValueChange = { llmOutText = it },
                    label = { Text("AI 助教输出 ($activeModelLabel · 元/百万 Tokens)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (refineModelLabel != null) {
                    OutlinedTextField(
                        value = refineInText,
                        onValueChange = { refineInText = it },
                        label = { Text("字幕精修输入 ($refineModelLabel · 元/百万 Tokens)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = refineOutText,
                        onValueChange = { refineOutText = it },
                        label = { Text("字幕精修输出 ($refineModelLabel · 元/百万 Tokens)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    text = "注：若大模型接口返回了真实 usage.prompt_tokens / completion_tokens，系统会优先按真实 Token 计费；否则按字符数自动估算。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = {
                        val asrVal = asrText.toFloatOrNull() ?: asrPrice
                        val inVal = llmInText.toFloatOrNull() ?: llmInPrice
                        val outVal = llmOutText.toFloatOrNull() ?: llmOutPrice
                        val refInVal = if (refineModelLabel != null) refineInText.toFloatOrNull() ?: refineInPrice else null
                        val refOutVal = if (refineModelLabel != null) refineOutText.toFloatOrNull() ?: refineOutPrice else null
                        onSave(asrVal, inVal, outVal, refInVal, refOutVal)
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("保存单价", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
