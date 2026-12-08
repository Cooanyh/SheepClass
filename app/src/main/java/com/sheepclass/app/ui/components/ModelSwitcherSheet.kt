package com.sheepclass.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.LlmProviderCatalog
import com.sheepclass.app.ui.settings.LlmProbeUiState
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusDisconnected
import com.sheepclass.app.ui.theme.StatusError

@Composable
fun SheepModelBadgePill(
    label: String,
    configured: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(CircleShape)
            .bouncyClick(scaleDown = 0.94f, haptic = true, onClick = onClick),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (configured) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (configured) StatusConnected else StatusDisconnected)
            )
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                modifier = Modifier.widthIn(max = 114.dp)
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = "切换模型",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelSwitcherSheet(
    settings: AppSettings,
    probeState: LlmProbeUiState,
    onSwitchProvider: (providerId: String, modelOverride: String?) -> Unit,
    onSaveProviderConfig: (providerId: String, apiKey: String, model: String, baseUrl: String) -> Unit,
    onFetchModels: (providerId: String, baseUrl: String, apiKey: String, onLoaded: (List<String>) -> Unit) -> Unit,
    onTestConnection: (baseUrl: String, apiKey: String, model: String) -> Unit,
    onClearProbeState: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptic = LocalHapticFeedback.current

    var browsingProviderId by remember(settings.llmProviderId) {
        mutableStateOf(settings.llmProviderId)
    }
    val initialConfig = remember(browsingProviderId, settings) {
        settings.configForProvider(browsingProviderId)
    }
    var editApiKey by remember(browsingProviderId) {
        mutableStateOf(initialConfig.apiKey)
    }
    var editModel by remember(browsingProviderId) {
        mutableStateOf(initialConfig.model)
    }
    var editBaseUrl by remember(browsingProviderId) {
        mutableStateOf(initialConfig.baseUrl)
    }
    var modelSearchQuery by remember(browsingProviderId) { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var showCredentialEditor by remember(browsingProviderId) {
        mutableStateOf(
            browsingProviderId == LlmProviderCatalog.CUSTOM_PROVIDER_ID ||
                !settings.isProviderConfigured(browsingProviderId) ||
                settings.availableModelsFor(browsingProviderId).isEmpty()
        )
    }

    val preset = LlmProviderCatalog.findById(browsingProviderId)
    val isBrowsingConfigured = settings.isProviderConfigured(browsingProviderId)
    val cachedModels = settings.availableModelsFor(browsingProviderId)
    val filteredModels = remember(cachedModels, modelSearchQuery) {
        val q = modelSearchQuery.trim()
        if (q.isEmpty()) cachedModels else cachedModels.filter { it.contains(q, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onClearProbeState()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "切换 AI 助教模型",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "当前生效：${settings.activeLlmBadgeLabel()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SheepStatusPill(
                    label = if (settings.hasValidLlmCredentials()) "已就绪" else "待配置",
                    active = settings.hasValidLlmCredentials(),
                    activeColor = StatusConnected,
                    inactiveColor = StatusDisconnected
                )
            }

            // Provider Cards Carousel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LlmProviderCatalog.presets.forEach { item ->
                    val isSelected = item.id == browsingProviderId
                    val isConfigured = settings.isProviderConfigured(item.id)
                    val isActive = item.id == settings.llmProviderId
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .bouncyClick(scaleDown = 0.95f, haptic = true) {
                                browsingProviderId = item.id
                                onClearProbeState()
                                val cfg = settings.configForProvider(item.id)
                                editApiKey = cfg.apiKey
                                editModel = cfg.model
                                editBaseUrl = cfg.baseUrl
                                modelSearchQuery = ""
                                showCredentialEditor = item.id == LlmProviderCatalog.CUSTOM_PROVIDER_ID ||
                                    !isConfigured ||
                                    cfg.availableModels.isEmpty()
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isConfigured) StatusConnected else StatusDisconnected)
                                )
                                Text(
                                    text = item.shortName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            Text(
                                text = when {
                                    isActive -> "使用中"
                                    isConfigured -> "已配密钥"
                                    else -> "未配置"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            // Dynamically Fetched Models
            if (cachedModels.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${preset.displayName} 已读取模型 (${cachedModels.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showCredentialEditor = !showCredentialEditor },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (showCredentialEditor) "收起配置" else "配置与测试",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (cachedModels.size > 6) {
                        OutlinedTextField(
                            value = modelSearchQuery,
                            onValueChange = { modelSearchQuery = it },
                            placeholder = { Text("搜索模型名称…") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredModels.take(24).forEach { modelId ->
                            val isCurrentActive = settings.llmProviderId == preset.id &&
                                settings.llmModel.equals(modelId, ignoreCase = true)
                            val isSelectedInSheet = editModel.equals(modelId, ignoreCase = true)
                            FilterChip(
                                selected = isCurrentActive || isSelectedInSheet,
                                onClick = {
                                    editModel = modelId
                                    if (editApiKey.isNotBlank()) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSaveProviderConfig(
                                            preset.id,
                                            editApiKey,
                                            modelId,
                                            editBaseUrl.ifBlank { preset.defaultBaseUrl }
                                        )
                                        onDismiss()
                                    } else {
                                        showCredentialEditor = true
                                    }
                                },
                                leadingIcon = if (isCurrentActive) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = { Text(modelId) }
                            )
                        }
                    }
                }
            }

            // Credential + Fetch Models + Connectivity Test Editor
            AnimatedVisibility(
                visible = showCredentialEditor || cachedModels.isEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = preset.keyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = editApiKey,
                            onValueChange = { editApiKey = it },
                            label = { Text("${preset.shortName} API Key") },
                            singleLine = true,
                            visualTransformation = if (showSecret) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showSecret) "隐藏" else "显示"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (preset.id == LlmProviderCatalog.CUSTOM_PROVIDER_ID) {
                            OutlinedTextField(
                                value = editBaseUrl,
                                onValueChange = { editBaseUrl = it },
                                label = { Text("接口地址 (Base URL)") },
                                placeholder = { Text("https://api.example.com/v1") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = editModel,
                            onValueChange = { editModel = it },
                            label = { Text("模型名称 (Model ID)") },
                            placeholder = { Text("输入 API Key 后点击下方「读取模型」或手填") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val base = editBaseUrl.ifBlank { preset.defaultBaseUrl }
                                    onFetchModels(preset.id, base, editApiKey) { models ->
                                        if (editModel.isBlank() && models.isNotEmpty()) {
                                            editModel = models.first()
                                        }
                                    }
                                },
                                enabled = !probeState.isFetchingModels && editApiKey.isNotBlank(),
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
                                    val base = editBaseUrl.ifBlank { preset.defaultBaseUrl }
                                    onTestConnection(base, editApiKey, editModel)
                                },
                                enabled = !probeState.isTestingConnection && editApiKey.isNotBlank() && editModel.isNotBlank(),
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

                        Button(
                            onClick = {
                                onSaveProviderConfig(
                                    preset.id,
                                    editApiKey,
                                    editModel,
                                    editBaseUrl.ifBlank { preset.defaultBaseUrl }
                                )
                                onClearProbeState()
                                onDismiss()
                            },
                            enabled = editApiKey.isNotBlank() &&
                                editModel.isNotBlank() &&
                                (editBaseUrl.isNotBlank() || preset.defaultBaseUrl.isNotBlank()),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            Text("保存并启用 ${preset.shortName}")
                        }
                    }
                }
            }

            if (!showCredentialEditor && isBrowsingConfigured && browsingProviderId != settings.llmProviderId) {
                Button(
                    onClick = {
                        onSwitchProvider(preset.id, editModel.takeIf { it.isNotBlank() })
                        onClearProbeState()
                        onDismiss()
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("立即切换到 ${preset.displayName}")
                }
            }
        }
    }
}

@Composable
fun ProbeFeedbackBanner(probeState: LlmProbeUiState) {
    val fetchMsg = probeState.fetchMessage
    val testMsg = probeState.testMessage
    if (fetchMsg.isNullOrBlank() && testMsg.isNullOrBlank()) return

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!fetchMsg.isNullOrBlank()) {
            val tint = if (probeState.fetchIsError) StatusError else StatusConnected
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tint.copy(alpha = 0.14f)
            ) {
                Text(
                    text = fetchMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = tint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
        if (!testMsg.isNullOrBlank()) {
            val tint = if (probeState.testSuccess == true) StatusConnected else StatusError
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tint.copy(alpha = 0.14f)
            ) {
                Text(
                    text = testMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = tint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}
