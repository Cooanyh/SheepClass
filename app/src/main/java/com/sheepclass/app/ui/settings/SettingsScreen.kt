package com.sheepclass.app.ui.settings

import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrAuthMode
import com.sheepclass.app.data.prefs.AsrEngineType
import com.sheepclass.app.data.prefs.LlmProviderCatalog
import com.sheepclass.app.data.prefs.OpenAiAsrPreset
import com.sheepclass.app.data.prefs.ThemeMode
import com.sheepclass.app.data.prefs.ThemePalette
import com.sheepclass.app.ui.components.ProbeFeedbackBanner
import com.sheepclass.app.ui.components.SheepExpandableSection
import com.sheepclass.app.ui.components.SheepRichText
import com.sheepclass.app.ui.components.SheepSectionHeader
import com.sheepclass.app.ui.components.SheepSegmentedControl
import com.sheepclass.app.ui.components.SheepSettingSwitchRow
import com.sheepclass.app.ui.components.SheepStatusPill
import com.sheepclass.app.ui.components.SheepSurfaceCard
import com.sheepclass.app.ui.components.SheepTopHeader
import com.sheepclass.app.ui.components.bouncyClick
import com.sheepclass.app.ui.theme.BlueDarkPrimary
import com.sheepclass.app.ui.theme.BlueLightPrimary
import com.sheepclass.app.ui.theme.DarkBackground
import com.sheepclass.app.ui.theme.DarkOutline
import com.sheepclass.app.ui.theme.DarkSurface
import com.sheepclass.app.ui.theme.LightBackground
import com.sheepclass.app.ui.theme.LightOutline
import com.sheepclass.app.ui.theme.LightSurface
import com.sheepclass.app.ui.theme.MonoDarkPrimary
import com.sheepclass.app.ui.theme.MonoLightPrimary
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusDisconnected
import com.sheepclass.app.ui.theme.StatusError
import com.sheepclass.app.ui.theme.TealDarkPrimary
import com.sheepclass.app.ui.theme.TealLightPrimary
import com.sheepclass.app.ui.theme.VioletDarkPrimary
import com.sheepclass.app.ui.theme.VioletLightPrimary
import com.sheepclass.app.ui.theme.resolveIsDarkTheme
import com.sheepclass.app.ui.update.AppUpdateUiState
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsSheetType(
    val title: String,
    val subtitle: String,
    val showSaveButton: Boolean
) {
    APPEARANCE("外观与主题", "支持深浅模式跟随设备系统，点击即刻换肤", false),
    ASR("语音转写 (ASR)", "配置豆包语音密钥与流式转写参数", true),
    AI_MODEL("AI 助教与模型", "选择厂商、读取真实模型并测试连通性", true),
    ACOUSTIC("教室收音与降噪", "根据座位远近切换收音策略或微调增益", true),
    AUTOMATION_SYSTEM("AI 自动化与后台保活", "课堂智能功能开关与长时防杀后台检查", true),
    APP_UPDATE("应用更新", "默认通过 OSS (static.coren.xin) 检查与下载更新", false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    showBackButton: Boolean = false,
    bottomContentPadding: Dp = 90.dp,
    costSummaryText: String = "",
    onOpenCostDetails: (() -> Unit)? = null,
    updateUiState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdate: () -> Unit = {},
    onDownloadOrInstallUpdate: () -> Unit = {},
    onUpdateCustomManifestUrl: (String) -> Unit = {},
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val persisted by viewModel.savedSettings.collectAsState()
    val probeState by viewModel.probeState.collectAsState()

    var draft by remember { mutableStateOf(persisted) }
    var initialized by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<SettingsSheetType?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(persisted) {
        if (!initialized) {
            draft = persisted
            initialized = true
        } else if (activeSheet == null) {
            draft = persisted
        } else {
            val mergedConfigs = draft.llmProviderConfigs.toMutableMap()
            persisted.llmProviderConfigs.forEach { (id, cfg) ->
                val localCfg = mergedConfigs[id]
                mergedConfigs[id] = (localCfg ?: cfg).copy(availableModels = cfg.availableModels)
            }
            draft = draft.copy(
                llmProviderConfigs = mergedConfigs
            )
        }
    }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val isIgnoringBattery = remember(context, activeSheet) {
        runCatching {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
    }

    fun openSheet(type: SettingsSheetType) {
        draft = persisted
        viewModel.clearProbeState()
        activeSheet = type
    }

    val acousticSummary = when {
        !persisted.vadEnabled && !persisted.hardwareNsEnabled && persisted.speechClarityBoost && persisted.dspMaxGain >= 14.0f ->
            "极速高敏 · 增益 ${String.format(Locale.US, "%.0f", persisted.dspMaxGain)}x"
        persisted.vadEnabled && !persisted.hardwareNsEnabled && persisted.dspMaxGain <= 12.0f ->
            "省流均衡 · 增益 ${String.format(Locale.US, "%.0f", persisted.dspMaxGain)}x"
        else ->
            "自定义调校 · 增益 ${String.format(Locale.US, "%.1f", persisted.dspMaxGain)}x"
    }

    Scaffold(
        modifier = Modifier.padding(bottom = if (showBackButton) 0.dp else bottomContentPadding),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (showBackButton) {
                TopAppBar(
                    title = { Text("设置") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                        }
                    }
                )
            } else {
                SheepTopHeader(
                    title = "设置",
                    subtitle = "所有配置均已收拢，点击对应项弹出设置"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Compact Connection Status Overview
            SheepSurfaceCard(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Text(
                    text = "服务连接状态",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SheepStatusPill(
                        label = if (persisted.hasValidAsrCredentials()) "语音转写：已就绪" else "语音转写：未填密钥",
                        active = persisted.hasValidAsrCredentials(),
                        activeColor = StatusConnected,
                        inactiveColor = StatusDisconnected,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(scaleDown = 0.96f, haptic = true) {
                                openSheet(SettingsSheetType.ASR)
                            }
                    )
                    SheepStatusPill(
                        label = if (persisted.hasValidLlmCredentials()) "AI 助教：已就绪" else "AI 助教：待配置",
                        active = persisted.hasValidLlmCredentials(),
                        activeColor = StatusConnected,
                        inactiveColor = StatusDisconnected,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(scaleDown = 0.96f, haptic = true) {
                                openSheet(SettingsSheetType.AI_MODEL)
                            }
                    )
                }
            }

            // Group 1: Core Configuration
            SheepSectionHeader(
                title = "核心配置",
                icon = Icons.Rounded.Tune
            )
            SheepSurfaceCard {
                SettingsNavRow(
                    icon = Icons.Rounded.Palette,
                    title = "外观与主题",
                    subtitle = "${persisted.themePalette.displayName} · ${persisted.themeMode.displayName}",
                    onClick = { openSheet(SettingsSheetType.APPEARANCE) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                SettingsNavRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "语音转写 (ASR)",
                    subtitle = if (persisted.hasValidAsrCredentials()) {
                        "已就绪 · ${persisted.asrEngineType.shortName} (${persisted.activeAsrModelLabel()})"
                    } else {
                        "未填密钥 · 当前：${persisted.asrEngineType.shortName} (${persisted.asrEngineType.badge})"
                    },
                    statusDotColor = if (persisted.hasValidAsrCredentials()) StatusConnected else StatusDisconnected,
                    onClick = { openSheet(SettingsSheetType.ASR) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                SettingsNavRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "AI 助教与字幕精修",
                    subtitle = buildString {
                        append(
                            if (persisted.hasValidLlmCredentials()) {
                                "助教: ${persisted.activeLlmBadgeLabel()}"
                            } else {
                                "助教: 未配置"
                            }
                        )
                        append(" · ")
                        append(
                            if (persisted.hasValidRefineLlmCredentials()) {
                                "精修: ${persisted.activeRefineLlmBadgeLabel()}"
                            } else {
                                "精修: 未配置"
                            }
                        )
                    },
                    statusDotColor = if (persisted.hasValidLlmCredentials() || persisted.hasValidRefineLlmCredentials()) {
                        StatusConnected
                    } else {
                        StatusDisconnected
                    },
                    onClick = { openSheet(SettingsSheetType.AI_MODEL) }
                )
            }

            // Group 2: Classroom Experience & System
            SheepSectionHeader(
                title = "收音与系统",
                icon = Icons.Rounded.BatteryChargingFull
            )
            SheepSurfaceCard {
                SettingsNavRow(
                    icon = Icons.Rounded.Bolt,
                    title = "教室收音与降噪",
                    subtitle = acousticSummary,
                    onClick = { openSheet(SettingsSheetType.ACOUSTIC) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                SettingsNavRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "AI 自动化与后台保活",
                    subtitle = buildString {
                        append(if (persisted.autoDetectTeacherQuestion) "提问雷达开" else "提问雷达关")
                        append(" · ")
                        append(if (persisted.autoPostClassSummary) "课后整理开" else "课后整理关")
                        append(" · ")
                        append(if (isIgnoringBattery) "保活已开" else "建议开启保活")
                    },
                    onClick = { openSheet(SettingsSheetType.AUTOMATION_SYSTEM) }
                )
                if (onOpenCostDetails != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    SettingsNavRow(
                        icon = Icons.Rounded.Payments,
                        title = "费用与用量详情",
                        subtitle = costSummaryText.ifBlank { "查看花费明细、Token 统计与自定义单价" },
                        onClick = onOpenCostDetails
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                SettingsNavRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "应用更新",
                    subtitle = when {
                        updateUiState.isChecking -> "正在检查更新…"
                        updateUiState.isDownloading -> "正在下载 v${updateUiState.availableRelease?.versionName.orEmpty()}…"
                        updateUiState.availableRelease != null -> "发现新版本 v${updateUiState.availableRelease.versionName}"
                        else -> "当前版本 v${updateUiState.currentVersionName} (${updateUiState.currentVersionCode})"
                    },
                    statusDotColor = if (updateUiState.availableRelease != null) StatusConnected else null,
                    onClick = { openSheet(SettingsSheetType.APP_UPDATE) }
                )
            }
        }
    }

    activeSheet?.let { sheetType ->
        FixedHeightSettingsSheet(
            title = sheetType.title,
            subtitle = sheetType.subtitle,
            showSaveButton = sheetType.showSaveButton,
            onSave = {
                viewModel.saveSettings(draft)
                Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                viewModel.clearProbeState()
                activeSheet = null
            },
            onDismiss = {
                viewModel.clearProbeState()
                activeSheet = null
            }
        ) {
            when (sheetType) {
                SettingsSheetType.APPEARANCE -> AppearanceSheetContent(
                    draft = draft,
                    onUpdateAppearance = { mode, palette ->
                        draft = draft.copy(themeMode = mode, themePalette = palette)
                        viewModel.updateAppearance(mode, palette)
                    }
                )

                SettingsSheetType.ASR -> AsrSheetContent(
                    draft = draft,
                    onUpdateDraft = { draft = it }
                )

                SettingsSheetType.AI_MODEL -> AiModelSheetContent(
                    draft = draft,
                    probeState = probeState,
                    onUpdateDraft = { draft = it },
                    onClearProbeState = viewModel::clearProbeState,
                    onFetchModels = { providerId, baseUrl, apiKey, onLoaded ->
                        viewModel.fetchModels(providerId, baseUrl, apiKey, onLoaded)
                    },
                    onTestConnection = { baseUrl, apiKey, model ->
                        viewModel.testConnection(baseUrl, apiKey, model)
                    }
                )

                SettingsSheetType.ACOUSTIC -> AcousticSheetContent(
                    draft = draft,
                    onUpdateDraft = { draft = it }
                )

                SettingsSheetType.AUTOMATION_SYSTEM -> AutomationSystemSheetContent(
                    draft = draft,
                    isIgnoringBattery = isIgnoringBattery,
                    onUpdateDraft = { draft = it },
                    onOpenBatterySettings = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }.onFailure {
                            Toast.makeText(context, "请在系统设置 -> 应用耗电管理中设为「不限制」", Toast.LENGTH_LONG).show()
                        }
                    },
                    onRequestReset = { showResetConfirm = true }
                )

                SettingsSheetType.APP_UPDATE -> AppUpdateSheetContent(
                    uiState = updateUiState,
                    onCheckForUpdate = onCheckForUpdate,
                    onDownloadOrInstall = onDownloadOrInstallUpdate,
                    onUpdateCustomManifestUrl = onUpdateCustomManifestUrl
                )
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("恢复推荐默认配置？") },
            text = { Text("将重置声学参数与连接地址为推荐默认值（不会立即退出当前页面，点击保存后生效）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        draft = AppSettings()
                        viewModel.saveSettings(draft)
                        showResetConfirm = false
                        activeSheet = null
                        Toast.makeText(context, "已恢复推荐默认配置", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("确认恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    statusDotColor: Color? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .bouncyClick(scaleDown = 0.985f, haptic = true, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FixedHeightSettingsSheet(
    title: String,
    subtitle: String,
    showSaveButton: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            // Fixed Sheet Header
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
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            // Independent Scrollable Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content
            )

            // Fixed Bottom Save Bar
            if (showSaveButton) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = onSave,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("保存配置", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSheetContent(
    draft: AppSettings,
    onUpdateAppearance: (ThemeMode, ThemePalette) -> Unit
) {
    val modes = ThemeMode.entries
    SheepSegmentedControl(
        items = modes.map { it.displayName },
        selectedIndex = modes.indexOf(draft.themeMode).coerceAtLeast(0),
        onSelect = { idx ->
            onUpdateAppearance(modes[idx], draft.themePalette)
        }
    )

    val previewDark = resolveIsDarkTheme(draft.themeMode, isSystemInDarkTheme())
    val palettePreviews = listOf(
        Triple(ThemePalette.MONO_INK, "极简黑白", if (previewDark) MonoDarkPrimary else MonoLightPrimary),
        Triple(ThemePalette.OCEAN_BLUE, "晴空蓝", if (previewDark) BlueDarkPrimary else BlueLightPrimary),
        Triple(ThemePalette.INDIGO_VIOLET, "星夜紫", if (previewDark) VioletDarkPrimary else VioletLightPrimary),
        Triple(ThemePalette.WARM_TEAL, "清雅青", if (previewDark) TealDarkPrimary else TealLightPrimary)
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        palettePreviews.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { (palette, name, accentColor) ->
                    ThemePreviewCard(
                        name = name,
                        accentColor = accentColor,
                        isDarkPreview = previewDark,
                        selected = draft.themePalette == palette,
                        onClick = { onUpdateAppearance(draft.themeMode, palette) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AsrSheetContent(
    draft: AppSettings,
    onUpdateDraft: (AppSettings) -> Unit
) {
    var showAsrSecret by remember { mutableStateOf(false) }

    Text(
        text = "识别引擎（按成本与体验自由切换）",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AsrEngineType.entries.forEach { engineType ->
            val selected = draft.asrEngineType == engineType
            FilterChip(
                selected = selected,
                onClick = { onUpdateDraft(draft.copy(asrEngineType = engineType)) },
                label = { Text("${engineType.shortName} · ${engineType.badge}") }
            )
        }
    }

    when (draft.asrEngineType) {
        AsrEngineType.OPENAI_AUDIO_SEGMENT -> {
            val activePreset = draft.inferOpenAiAsrPreset()
            Text(
                text = "快速预设",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OpenAiAsrPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = activePreset == preset,
                        onClick = { onUpdateDraft(draft.applyOpenAiAsrPreset(preset)) },
                        label = { Text(preset.shortName) }
                    )
                }
            }
            Text(
                text = "硅基流动 TeleSpeechASR / SenseVoiceSmall 目前免费且国内直连；自建 Faster-Whisper / FunASR 选「自定义/自建」填内网或公网 Base URL 即可（本地地址可不填 Key）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SecretField(
                value = draft.asrOpenAiApiKey,
                onValueChange = { onUpdateDraft(draft.copy(asrOpenAiApiKey = it)) },
                label = "API Key (${activePreset.shortName})",
                helperText = "若配置与 AI 助教同平台（如硅基流动），可直接填同一个 sk-... 密钥",
                visible = showAsrSecret,
                onToggleVisible = { showAsrSecret = !showAsrSecret }
            )
            OutlinedTextField(
                value = draft.asrOpenAiModel,
                onValueChange = { onUpdateDraft(draft.copy(asrOpenAiModel = it)) },
                label = { Text("转写模型 ID") },
                placeholder = { Text("TeleAI/TeleSpeechASR") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.asrOpenAiBaseUrl,
                onValueChange = { onUpdateDraft(draft.copy(asrOpenAiBaseUrl = it)) },
                label = { Text("接口地址 (Base URL)") },
                placeholder = { Text("https://api.siliconflow.cn/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        AsrEngineType.DASHSCOPE_QWEN_SEGMENT -> {
            Text(
                text = "按有效人声切片调用 qwen3-asr-flash（约 ¥0.79/h，新人送 10h），国内直连且支持课前热词上下文。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SecretField(
                value = draft.asrDashScopeApiKey,
                onValueChange = { onUpdateDraft(draft.copy(asrDashScopeApiKey = it)) },
                label = "阿里云百炼 API Key",
                helperText = "来自阿里云百炼控制台 (bailian.console.aliyun.com)",
                visible = showAsrSecret,
                onToggleVisible = { showAsrSecret = !showAsrSecret }
            )
            OutlinedTextField(
                value = draft.asrDashScopeSegmentModel,
                onValueChange = { onUpdateDraft(draft.copy(asrDashScopeSegmentModel = it)) },
                label = { Text("百炼切片模型 ID") },
                placeholder = { Text("qwen3-asr-flash") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            SheepExpandableSection(
                title = "高级接口地址",
                subtitle = "默认北京地域 compatible-mode/v1"
            ) {
                OutlinedTextField(
                    value = draft.asrDashScopeBaseUrl,
                    onValueChange = { onUpdateDraft(draft.copy(asrDashScopeBaseUrl = it)) },
                    label = { Text("百炼 Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        AsrEngineType.DASHSCOPE_REALTIME -> {
            Text(
                text = "逐字实时流式识别，支持板书/静默自动断连省流，开口自动重连不吞字。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SecretField(
                value = draft.asrDashScopeApiKey,
                onValueChange = { onUpdateDraft(draft.copy(asrDashScopeApiKey = it)) },
                label = "阿里云百炼 API Key",
                helperText = "来自阿里云百炼控制台 (bailian.console.aliyun.com)",
                visible = showAsrSecret,
                onToggleVisible = { showAsrSecret = !showAsrSecret }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("paraformer-realtime-v2", "qwen3-asr-flash-realtime").forEach { modelId ->
                    FilterChip(
                        selected = draft.asrDashScopeRealtimeModel == modelId,
                        onClick = { onUpdateDraft(draft.copy(asrDashScopeRealtimeModel = modelId)) },
                        label = { Text(modelId) }
                    )
                }
            }
            IdleDisconnectSlider(
                seconds = draft.asrIdleDisconnectSec,
                onChange = { onUpdateDraft(draft.copy(asrIdleDisconnectSec = it)) }
            )
            SheepExpandableSection(
                title = "高级 WebSocket 地址",
                subtitle = "默认 wss://dashscope.aliyuncs.com/api-ws/v1/inference/"
            ) {
                OutlinedTextField(
                    value = draft.asrDashScopeWsUrl,
                    onValueChange = { onUpdateDraft(draft.copy(asrDashScopeWsUrl = it)) },
                    label = { Text("WebSocket 地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        AsrEngineType.VOLC_REALTIME -> {
            if (draft.authMode == AsrAuthMode.SINGLE_KEY) {
                SecretField(
                    value = draft.asrApiKey,
                    onValueChange = { onUpdateDraft(draft.copy(asrApiKey = it)) },
                    label = "语音转写密钥 (豆包语音)",
                    helperText = "用于实时听写老师讲课，来自「豆包语音控制台 -> API Key 管理」",
                    visible = showAsrSecret,
                    onToggleVisible = { showAsrSecret = !showAsrSecret }
                )
            } else {
                OutlinedTextField(
                    value = draft.asrAppKey,
                    onValueChange = { onUpdateDraft(draft.copy(asrAppKey = it)) },
                    label = { Text("应用 AppID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SecretField(
                    value = draft.asrAccessKey,
                    onValueChange = { onUpdateDraft(draft.copy(asrAccessKey = it)) },
                    label = "访问令牌 (Access Token)",
                    helperText = "来自旧版语音技术控制台",
                    visible = showAsrSecret,
                    onToggleVisible = { showAsrSecret = !showAsrSecret }
                )
            }

            IdleDisconnectSlider(
                seconds = draft.asrIdleDisconnectSec,
                onChange = { onUpdateDraft(draft.copy(asrIdleDisconnectSec = it)) }
            )

            SheepSettingSwitchRow(
                title = "云端二次重校对",
                subtitle = "说完一整句后再用高精度模型复核一次，准确率更高",
                checked = draft.asrEnableNonstream,
                onCheckedChange = { onUpdateDraft(draft.copy(asrEnableNonstream = it)) }
            )

            SheepExpandableSection(
                title = "高级语音参数（一般不用改）",
                subtitle = "切换新旧版鉴权、接口地址与 Resource ID"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.authMode == AsrAuthMode.SINGLE_KEY,
                        onClick = { onUpdateDraft(draft.copy(authMode = AsrAuthMode.SINGLE_KEY)) },
                        label = { Text("新版单密钥") }
                    )
                    FilterChip(
                        selected = draft.authMode == AsrAuthMode.LEGACY_DUAL_KEY,
                        onClick = { onUpdateDraft(draft.copy(authMode = AsrAuthMode.LEGACY_DUAL_KEY)) },
                        label = { Text("旧版双密钥") }
                    )
                }

                OutlinedTextField(
                    value = draft.asrEndpoint,
                    onValueChange = { onUpdateDraft(draft.copy(asrEndpoint = it)) },
                    label = { Text("语音转写接口地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = draft.asrResourceId,
                    onValueChange = { onUpdateDraft(draft.copy(asrResourceId = it)) },
                    label = { Text("语音模型资源 ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun IdleDisconnectSlider(
    seconds: Int,
    onChange: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = if (seconds <= 0) "静默自动断连：已关闭（全程保持连接）" else "静默自动断连：${seconds} 秒无人声自动断开省流",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = seconds.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(0, 20)) },
            valueRange = 0f..20f,
            steps = 19
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiModelSheetContent(
    draft: AppSettings,
    probeState: LlmProbeUiState,
    onUpdateDraft: (AppSettings) -> Unit,
    onClearProbeState: () -> Unit,
    onFetchModels: (providerId: String, baseUrl: String, apiKey: String, onLoaded: (List<String>) -> Unit) -> Unit,
    onTestConnection: (baseUrl: String, apiKey: String, model: String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showLlmSecret by remember { mutableStateOf(false) }
    var modelSearchQuery by remember(draft.llmProviderId, draft.refineLlmProviderId, selectedTab) { mutableStateOf("") }

    SheepSegmentedControl(
        items = listOf("AI 助教模型", "字幕精修模型"),
        selectedIndex = selectedTab,
        onSelect = {
            selectedTab = it
            onClearProbeState()
        },
        modifier = Modifier.fillMaxWidth()
    )

    if (selectedTab == 1) {
        RefineLlmTabContent(
            draft = draft,
            probeState = probeState,
            showLlmSecret = showLlmSecret,
            onToggleSecret = { showLlmSecret = !showLlmSecret },
            modelSearchQuery = modelSearchQuery,
            onQueryChange = { modelSearchQuery = it },
            onUpdateDraft = onUpdateDraft,
            onClearProbeState = onClearProbeState,
            onFetchModels = onFetchModels,
            onTestConnection = onTestConnection
        )
        return
    }

    val activePreset = LlmProviderCatalog.findById(draft.llmProviderId)
    val availableModels = draft.availableModelsFor(draft.llmProviderId)
    val filteredModels = remember(availableModels, modelSearchQuery) {
        val q = modelSearchQuery.trim()
        if (q.isEmpty()) availableModels else availableModels.filter { it.contains(q, ignoreCase = true) }
    }

    Text(
        text = "模型服务厂商",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LlmProviderCatalog.presets.forEach { preset ->
            val selected = draft.llmProviderId == preset.id
            val configured = draft.isProviderConfigured(preset.id)
            FilterChip(
                selected = selected,
                onClick = {
                    onUpdateDraft(draft.switchLlmProvider(preset.id))
                    modelSearchQuery = ""
                    onClearProbeState()
                },
                leadingIcon = if (configured) {
                    {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StatusConnected)
                        )
                    }
                } else null,
                label = { Text(preset.shortName) }
            )
        }
    }

    SecretField(
        value = draft.llmApiKey,
        onValueChange = { onUpdateDraft(draft.updateCurrentLlmCredentials(apiKey = it)) },
        label = "${activePreset.displayName} API Key",
        helperText = "${activePreset.keyHint}，切换厂商时会自动记忆各自的密钥",
        visible = showLlmSecret,
        onToggleVisible = { showLlmSecret = !showLlmSecret }
    )

    if (activePreset.id == LlmProviderCatalog.CUSTOM_PROVIDER_ID) {
        OutlinedTextField(
            value = draft.llmBaseUrl,
            onValueChange = { onUpdateDraft(draft.updateCurrentLlmCredentials(baseUrl = it)) },
            label = { Text("AI 接口地址 (Base URL)") },
            placeholder = { Text("https://api.example.com/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton(
            onClick = {
                val base = draft.llmBaseUrl.ifBlank { activePreset.defaultBaseUrl }
                onFetchModels(draft.llmProviderId, base, draft.llmApiKey) { loaded ->
                    if (draft.llmModel.isBlank() && loaded.isNotEmpty()) {
                        onUpdateDraft(draft.updateCurrentLlmCredentials(model = loaded.first()))
                    }
                }
            },
            enabled = !probeState.isFetchingModels && draft.llmApiKey.isNotBlank(),
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (probeState.isFetchingModels) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (probeState.isFetchingModels) "读取中" else "读取模型", maxLines = 1, softWrap = false)
        }

        OutlinedButton(
            onClick = {
                val base = draft.llmBaseUrl.ifBlank { activePreset.defaultBaseUrl }
                onTestConnection(base, draft.llmApiKey, draft.llmModel)
            },
            enabled = !probeState.isTestingConnection &&
                draft.llmApiKey.isNotBlank() &&
                draft.llmModel.isNotBlank(),
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (probeState.isTestingConnection) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (probeState.isTestingConnection) "测试中" else "测试连通性", maxLines = 1, softWrap = false)
        }
    }

    ProbeFeedbackBanner(probeState = probeState)

    if (availableModels.isNotEmpty()) {
        Text(
            text = "已读取可用模型 (${availableModels.size}) · 点击选择",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (availableModels.size > 6) {
            OutlinedTextField(
                value = modelSearchQuery,
                onValueChange = { modelSearchQuery = it },
                placeholder = { Text("搜索模型…") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            filteredModels.take(24).forEach { modelId ->
                val selected = draft.llmModel.equals(modelId, ignoreCase = true)
                FilterChip(
                    selected = selected,
                    onClick = {
                        onUpdateDraft(draft.updateCurrentLlmCredentials(model = modelId))
                    },
                    label = { Text(modelId) }
                )
            }
        }
    }

    OutlinedTextField(
        value = draft.llmModel,
        onValueChange = { onUpdateDraft(draft.updateCurrentLlmCredentials(model = it)) },
        label = { Text("当前选用模型 (Model ID)") },
        placeholder = { Text("点击「读取模型」选择，或手填接入点 ID") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    if (activePreset.id != LlmProviderCatalog.CUSTOM_PROVIDER_ID) {
        SheepExpandableSection(
            title = "自定义接口地址",
            subtitle = "使用中转代理时可手动修改 Base URL"
        ) {
            OutlinedTextField(
                value = draft.llmBaseUrl,
                onValueChange = { onUpdateDraft(draft.updateCurrentLlmCredentials(baseUrl = it)) },
                label = { Text("AI 接口地址 (Base URL)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefineLlmTabContent(
    draft: AppSettings,
    probeState: LlmProbeUiState,
    showLlmSecret: Boolean,
    onToggleSecret: () -> Unit,
    modelSearchQuery: String,
    onQueryChange: (String) -> Unit,
    onUpdateDraft: (AppSettings) -> Unit,
    onClearProbeState: () -> Unit,
    onFetchModels: (providerId: String, baseUrl: String, apiKey: String, onLoaded: (List<String>) -> Unit) -> Unit,
    onTestConnection: (baseUrl: String, apiKey: String, model: String) -> Unit
) {
    SheepSettingSwitchRow(
        title = "使用独立精修模型（省钱推荐）",
        subtitle = "字幕纠错只需轻量便宜/免费模型（如 Qwen2.5-7B / GLM-4-Flash / Doubao-Lite），无需占用主助教强模型额度",
        checked = draft.refineLlmSeparate,
        onCheckedChange = { onUpdateDraft(draft.copy(refineLlmSeparate = it)) }
    )

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "批量精修句数：每 ${draft.refineBatchSize} 句调用一次（跳过 ≤4 字短语气词）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = draft.refineBatchSize.toFloat(),
            onValueChange = { onUpdateDraft(draft.copy(refineBatchSize = it.roundToInt().coerceIn(2, 12))) },
            valueRange = 2f..12f,
            steps = 9
        )
    }

    if (!draft.refineLlmSeparate) {
        Text(
            text = "当前已关闭独立精修模型，将直接复用「AI 助教模型」进行字幕纠错。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    val activePreset = LlmProviderCatalog.findById(draft.refineLlmProviderId)
    val availableModels = draft.availableModelsFor(draft.refineLlmProviderId)
    val filteredModels = remember(availableModels, modelSearchQuery) {
        val q = modelSearchQuery.trim()
        if (q.isEmpty()) availableModels else availableModels.filter { it.contains(q, ignoreCase = true) }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LlmProviderCatalog.presets.forEach { preset ->
            val selected = draft.refineLlmProviderId == preset.id
            FilterChip(
                selected = selected,
                onClick = {
                    onUpdateDraft(draft.switchRefineLlmProvider(preset.id))
                    onQueryChange("")
                    onClearProbeState()
                },
                label = { Text(preset.shortName) }
            )
        }
    }

    SecretField(
        value = draft.refineLlmApiKey,
        onValueChange = { onUpdateDraft(draft.copy(refineLlmApiKey = it)) },
        label = "${activePreset.displayName} 精修 API Key",
        helperText = "若与 AI 助教同平台可直接填同一密钥",
        visible = showLlmSecret,
        onToggleVisible = onToggleSecret
    )

    if (activePreset.id == LlmProviderCatalog.CUSTOM_PROVIDER_ID) {
        OutlinedTextField(
            value = draft.refineLlmBaseUrl,
            onValueChange = { onUpdateDraft(draft.copy(refineLlmBaseUrl = it)) },
            label = { Text("精修接口地址 (Base URL)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton(
            onClick = {
                val base = draft.refineLlmBaseUrl.ifBlank { activePreset.defaultBaseUrl }
                onFetchModels(draft.refineLlmProviderId, base, draft.refineLlmApiKey) { loaded ->
                    if (draft.refineLlmModel.isBlank() && loaded.isNotEmpty()) {
                        onUpdateDraft(draft.copy(refineLlmModel = loaded.first()))
                    }
                }
            },
            enabled = !probeState.isFetchingModels && draft.refineLlmApiKey.isNotBlank(),
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (probeState.isFetchingModels) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (probeState.isFetchingModels) "读取中" else "读取模型", maxLines = 1, softWrap = false)
        }

        OutlinedButton(
            onClick = {
                val base = draft.refineLlmBaseUrl.ifBlank { activePreset.defaultBaseUrl }
                onTestConnection(base, draft.refineLlmApiKey, draft.refineLlmModel)
            },
            enabled = !probeState.isTestingConnection &&
                draft.refineLlmApiKey.isNotBlank() &&
                draft.refineLlmModel.isNotBlank(),
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (probeState.isTestingConnection) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (probeState.isTestingConnection) "测试中" else "测试连通性", maxLines = 1, softWrap = false)
        }
    }

    ProbeFeedbackBanner(probeState = probeState)

    if (availableModels.isNotEmpty()) {
        if (availableModels.size > 6) {
            OutlinedTextField(
                value = modelSearchQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("搜索精修模型…") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            filteredModels.take(24).forEach { modelId ->
                val selected = draft.refineLlmModel.equals(modelId, ignoreCase = true)
                FilterChip(
                    selected = selected,
                    onClick = { onUpdateDraft(draft.copy(refineLlmModel = modelId)) },
                    label = { Text(modelId) }
                )
            }
        }
    }

    OutlinedTextField(
        value = draft.refineLlmModel,
        onValueChange = { onUpdateDraft(draft.copy(refineLlmModel = it)) },
        label = { Text("精修模型 ID") },
        placeholder = { Text("如 Qwen/Qwen2.5-7B-Instruct 或 glm-4-flash") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = if (draft.refineLlmInputPricePerMillionCny == 0f) "0" else draft.refineLlmInputPricePerMillionCny.toString(),
            onValueChange = { text ->
                val parsed = text.toFloatOrNull()
                if (parsed != null) onUpdateDraft(draft.copy(refineLlmInputPricePerMillionCny = parsed.coerceAtLeast(0f)))
            },
            label = { Text("输入单价 (¥/1M)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = if (draft.refineLlmOutputPricePerMillionCny == 0f) "0" else draft.refineLlmOutputPricePerMillionCny.toString(),
            onValueChange = { text ->
                val parsed = text.toFloatOrNull()
                if (parsed != null) onUpdateDraft(draft.copy(refineLlmOutputPricePerMillionCny = parsed.coerceAtLeast(0f)))
            },
            label = { Text("输出单价 (¥/1M)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AcousticSheetContent(
    draft: AppSettings,
    onUpdateDraft: (AppSettings) -> Unit
) {
    val isHighSensitivityPreset = !draft.vadEnabled && !draft.hardwareNsEnabled &&
        draft.speechClarityBoost && draft.dspMaxGain >= 14.0f
    val isBalancedPreset = draft.vadEnabled && !draft.hardwareNsEnabled && draft.dspMaxGain <= 12.0f

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PresetModeCard(
            title = "极速高敏",
            badge = "推荐后排",
            description = "放大远处轻声、开口秒出字，不怕小声漏听",
            icon = Icons.Rounded.Bolt,
            selected = isHighSensitivityPreset,
            onClick = {
                onUpdateDraft(
                    draft.copy(
                        dspMaxGain = 15.0f,
                        dspNoiseGateRms = 10.0f,
                        hardwareNsEnabled = false,
                        vadEnabled = false,
                        speechClarityBoost = true,
                        asrEnableNonstream = true
                    )
                )
            },
            modifier = Modifier.weight(1f)
        )
        PresetModeCard(
            title = "省流均衡",
            badge = "安静教室",
            description = "没人讲话时暂停上传，省流量并过滤翻书声",
            icon = Icons.Rounded.Tune,
            selected = isBalancedPreset,
            onClick = {
                onUpdateDraft(
                    draft.copy(
                        dspMaxGain = 10.0f,
                        dspNoiseGateRms = 15.0f,
                        hardwareNsEnabled = false,
                        vadEnabled = true,
                        speechClarityBoost = true
                    )
                )
            },
            modifier = Modifier.weight(1f)
        )
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("远处人声放大上限", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = String.format(Locale.US, "%.1f 倍", draft.dspMaxGain),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = draft.dspMaxGain,
            onValueChange = {
                val snapped = (it * 2f).roundToInt() / 2f
                onUpdateDraft(
                    draft.copy(
                        dspMaxGain = snapped.coerceIn(
                            AppSettings.MIN_DSP_MAX_GAIN,
                            AppSettings.MAX_DSP_MAX_GAIN
                        )
                    )
                )
            },
            valueRange = AppSettings.MIN_DSP_MAX_GAIN..AppSettings.MAX_DSP_MAX_GAIN
        )
        Text(
            text = "坐得越靠后或老师声音越小，可适当调高（建议 10~15 倍）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("静音忽略门槛", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "${draft.dspNoiseGateRms.roundToInt()}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = draft.dspNoiseGateRms,
            onValueChange = {
                onUpdateDraft(
                    draft.copy(
                        dspNoiseGateRms = it.roundToInt().toFloat().coerceIn(
                            AppSettings.MIN_DSP_NOISE_GATE_RMS,
                            AppSettings.MAX_DSP_NOISE_GATE_RMS
                        )
                    )
                )
            },
            valueRange = AppSettings.MIN_DSP_NOISE_GATE_RMS..AppSettings.MAX_DSP_NOISE_GATE_RMS
        )
        Text(
            text = "数值越小越灵敏，数值越大越能忽略空调和翻书底噪",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    SheepSettingSwitchRow(
        title = "只传人声（省流量模式）",
        subtitle = "无人说话时不上传音频；若追求零延迟和极轻声捕获可关闭",
        checked = draft.vadEnabled,
        onCheckedChange = { onUpdateDraft(draft.copy(vadEnabled = it)) }
    )

    SheepSettingSwitchRow(
        title = "远场清晰度增强",
        subtitle = "提亮老师讲话的清辅音，减少教室回音带来的闷糊感",
        checked = draft.speechClarityBoost,
        onCheckedChange = { onUpdateDraft(draft.copy(speechClarityBoost = it)) }
    )

    SheepSettingSwitchRow(
        title = "手机自带通话降噪",
        subtitle = "远场听课建议关闭，防止手机把远处老师的声音误当噪音消除",
        checked = draft.hardwareNsEnabled,
        onCheckedChange = { onUpdateDraft(draft.copy(hardwareNsEnabled = it)) }
    )
}

@Composable
private fun AutomationSystemSheetContent(
    draft: AppSettings,
    isIgnoringBattery: Boolean,
    onUpdateDraft: (AppSettings) -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestReset: () -> Unit
) {
    SheepSettingSwitchRow(
        title = "自动识别老师提问并秒答",
        subtitle = "听见老师提问时，顶部自动弹出简洁救场答案与解析",
        checked = draft.autoDetectTeacherQuestion,
        onCheckedChange = { onUpdateDraft(draft.copy(autoDetectTeacherQuestion = it)) }
    )
    SheepSettingSwitchRow(
        title = "实时错别字与专业术语校对",
        subtitle = "每 2 句（或停顿 8 秒）后台静默修正同音错字",
        checked = draft.llmEnabled,
        onCheckedChange = { onUpdateDraft(draft.copy(llmEnabled = it)) }
    )
    SheepSettingSwitchRow(
        title = "下课自动生成全文、汇报与导图",
        subtitle = "点击「结束课堂」后自动整理整节课笔记与思维导图",
        checked = draft.autoPostClassSummary,
        onCheckedChange = { onUpdateDraft(draft.copy(autoPostClassSummary = it)) }
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

    Text(
        text = "长时上课后台保活",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SheepStatusPill(
            label = if (isIgnoringBattery) "已加入电池白名单" else "建议开启无限制耗电",
            active = isIgnoringBattery,
            activeColor = StatusConnected,
            inactiveColor = MaterialTheme.colorScheme.tertiary
        )
        OutlinedButton(
            onClick = onOpenBatterySettings,
            shape = CircleShape
        ) {
            Text(if (isIgnoringBattery) "查看设置" else "去开启", maxLines = 1, softWrap = false)
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

    OutlinedButton(
        onClick = onRequestReset,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("恢复推荐默认配置", maxLines = 1, softWrap = false)
    }
}

@Composable
private fun AppUpdateSheetContent(
    uiState: AppUpdateUiState,
    onCheckForUpdate: () -> Unit,
    onDownloadOrInstall: () -> Unit,
    onUpdateCustomManifestUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val release = uiState.availableRelease
    val isReadyToInstall = uiState.downloadedApkFile?.exists() == true

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "当前版本 v${uiState.currentVersionName}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Build ${uiState.currentVersionCode}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SheepStatusPill(
            label = if (release != null) "可更新 v${release.versionName}" else "已是最新",
            active = release != null,
            activeColor = StatusConnected,
            inactiveColor = StatusDisconnected
        )
    }

    if (uiState.isDownloading) {
        val p = uiState.downloadProgress
        if (p > 0f) {
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )
        }
    }

    if (!uiState.statusMessage.isNullOrBlank()) {
        val tint = if (uiState.isError) StatusError else StatusConnected
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.14f)
        ) {
            Text(
                text = uiState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = tint,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onCheckForUpdate,
            enabled = !uiState.isChecking && !uiState.isDownloading,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (uiState.isChecking) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(if (uiState.isChecking) "检查中…" else "检查更新", maxLines = 1, softWrap = false)
        }

        if (release != null) {
            Button(
                onClick = {
                    if (release.downloadUrl.isNotBlank()) {
                        onDownloadOrInstall()
                    } else if (release.htmlUrl.isNotBlank()) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(release.htmlUrl))
                            )
                        }
                    }
                },
                enabled = !uiState.isDownloading,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f)
            ) {
                val pct = (uiState.downloadProgress * 100).toInt().coerceIn(0, 100)
                Text(
                    text = when {
                        uiState.isDownloading -> "下载中 $pct%"
                        isReadyToInstall -> "立即安装"
                        release.downloadUrl.isNotBlank() -> "下载更新"
                        else -> "前往发布页"
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }

    if (release != null) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "v${release.versionName} 更新日志",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                SheepRichText(
                    markdown = release.changelog.ifBlank { "优化体验与已知问题修复。" }
                )
            }
        }
    }

    SheepExpandableSection(
        title = "自定义更新清单地址（可选）",
        subtitle = "默认：static.coren.xin/software/update/sheepclass/stackbricks_manifest.json"
    ) {
        OutlinedTextField(
            value = uiState.customManifestUrl,
            onValueChange = onUpdateCustomManifestUrl,
            label = { Text("自定义 stackbricks_manifest.json 地址") },
            placeholder = { Text("https://static.coren.xin/software/update/sheepclass/stackbricks_manifest.json") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PresetModeCard(
    title: String,
    badge: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .bouncyClick(scaleDown = 0.97f, haptic = true, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    helperText: String,
    visible: Boolean,
    onToggleVisible: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = onToggleVisible) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (visible) "隐藏密钥" else "显示密钥"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = helperText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun ThemePreviewCard(
    name: String,
    accentColor: Color,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isDarkPreview) DarkBackground else LightBackground
    val cardColor = if (isDarkPreview) DarkSurface else LightSurface
    val lineColor = if (isDarkPreview) DarkOutline else LightOutline
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.02f else 1.0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
        label = "themeCardScale"
    )

    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .bouncyClick(scaleDown = 0.97f, haptic = true, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accentColor else lineColor
        )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = cardColor,
                border = BorderStroke(0.5.dp, lineColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.35f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(lineColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(lineColor.copy(alpha = 0.7f))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isDarkPreview) Color(0xFFF4F4F5) else Color(0xFF111827)
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = if (isDarkPreview && accentColor == MonoDarkPrimary) Color.Black else Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}
