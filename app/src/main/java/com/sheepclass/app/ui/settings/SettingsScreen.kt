package com.sheepclass.app.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.AsrAuthMode
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val persisted by viewModel.savedSettings.collectAsState()
    val savedMessage by viewModel.savedMessage.collectAsState()

    var draft by remember(persisted) { mutableStateOf(persisted) }
    var showAsrSecrets by remember { mutableStateOf(false) }
    var showLlmSecret by remember { mutableStateOf(false) }

    LaunchedEffect(savedMessage) {
        if (!savedMessage.isNullOrBlank()) {
            Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("声学与模型设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard(title = "1. 火山引擎大模型 ASR 配置") {
                Text(
                    text = "鉴权模式",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = draft.authMode == AsrAuthMode.SINGLE_KEY,
                        onClick = { draft = draft.copy(authMode = AsrAuthMode.SINGLE_KEY) },
                        label = { Text("新版单 Key") }
                    )
                    FilterChip(
                        selected = draft.authMode == AsrAuthMode.LEGACY_DUAL_KEY,
                        onClick = { draft = draft.copy(authMode = AsrAuthMode.LEGACY_DUAL_KEY) },
                        label = { Text("旧版双 Key") }
                    )
                }

                if (draft.authMode == AsrAuthMode.SINGLE_KEY) {
                    SecretTextField(
                        value = draft.asrApiKey,
                        onValueChange = { draft = draft.copy(asrApiKey = it) },
                        label = "X-Api-Key",
                        placeholder = "填入火山豆包语音控制台 App Key",
                        visible = showAsrSecrets,
                        onToggleVisible = { showAsrSecrets = !showAsrSecrets }
                    )
                } else {
                    OutlinedTextField(
                        value = draft.asrAppKey,
                        onValueChange = { draft = draft.copy(asrAppKey = it) },
                        label = { Text("X-Api-App-Key (AppID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecretTextField(
                        value = draft.asrAccessKey,
                        onValueChange = { draft = draft.copy(asrAccessKey = it) },
                        label = "X-Api-Access-Key (Access Token)",
                        placeholder = "填入 Access Token",
                        visible = showAsrSecrets,
                        onToggleVisible = { showAsrSecrets = !showAsrSecrets }
                    )
                }

                OutlinedTextField(
                    value = draft.asrEndpoint,
                    onValueChange = { draft = draft.copy(asrEndpoint = it) },
                    label = { Text("WebSocket 端点") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.asrEndpoint == AppSettings.DEFAULT_ASR_ENDPOINT,
                        onClick = { draft = draft.copy(asrEndpoint = AppSettings.DEFAULT_ASR_ENDPOINT) },
                        label = { Text("bigmodel_async (推荐)") }
                    )
                    FilterChip(
                        selected = draft.asrEndpoint == AppSettings.LEGACY_ASR_ENDPOINT,
                        onClick = { draft = draft.copy(asrEndpoint = AppSettings.LEGACY_ASR_ENDPOINT) },
                        label = { Text("bigmodel") }
                    )
                }

                OutlinedTextField(
                    value = draft.asrResourceId,
                    onValueChange = { draft = draft.copy(asrResourceId = it) },
                    label = { Text("X-Api-Resource-Id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.asrResourceId == AppSettings.DEFAULT_ASR_RESOURCE_ID,
                        onClick = { draft = draft.copy(asrResourceId = AppSettings.DEFAULT_ASR_RESOURCE_ID) },
                        label = { Text("Seed-ASR 2.0") }
                    )
                    FilterChip(
                        selected = draft.asrResourceId == AppSettings.LEGACY_ASR_RESOURCE_ID,
                        onClick = { draft = draft.copy(asrResourceId = AppSettings.LEGACY_ASR_RESOURCE_ID) },
                        label = { Text("BigASR 1.0") }
                    )
                }

                SwitchRow(
                    title = "开启云端二遍重打分 (enable_nonstream)",
                    subtitle = "流式快速出草稿，分句后用非流式重识别提高定稿准确率",
                    checked = draft.asrEnableNonstream,
                    onCheckedChange = { draft = draft.copy(asrEnableNonstream = it) }
                )
            }

            SectionCard(title = "2. 远场声学 DSP 与 Silero VAD") {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("最大动态增益倍数", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = String.format(Locale.US, "%.1fx", draft.dspMaxGain),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = draft.dspMaxGain,
                        onValueChange = {
                            val snapped = (it * 2f).roundToInt() / 2f
                            draft = draft.copy(
                                dspMaxGain = snapped.coerceIn(
                                    AppSettings.MIN_DSP_MAX_GAIN,
                                    AppSettings.MAX_DSP_MAX_GAIN
                                )
                            )
                        },
                        valueRange = AppSettings.MIN_DSP_MAX_GAIN..AppSettings.MAX_DSP_MAX_GAIN
                    )
                    Text(
                        text = "目标响度 targetRms=${draft.dspTargetRms.toInt()}，配合 80Hz 高通滤波与软限幅防止爆音",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("静音底噪保护门限 (RMS)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${draft.dspNoiseGateRms.roundToInt()}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = draft.dspNoiseGateRms,
                        onValueChange = {
                            draft = draft.copy(
                                dspNoiseGateRms = it.roundToInt().toFloat().coerceIn(
                                    AppSettings.MIN_DSP_NOISE_GATE_RMS,
                                    AppSettings.MAX_DSP_NOISE_GATE_RMS
                                )
                            )
                        },
                        valueRange = AppSettings.MIN_DSP_NOISE_GATE_RMS..AppSettings.MAX_DSP_NOISE_GATE_RMS
                    )
                    Text(
                        text = "低于门限时保持 1.0x 增益，防止教室风扇/空调底噪被拉高",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                SwitchRow(
                    title = "端侧 Silero VAD 声学门控",
                    subtitle = "Mode.NORMAL + 320ms 环形预缓冲，静默不推流省流量，开口不吞字",
                    checked = draft.vadEnabled,
                    onCheckedChange = { draft = draft.copy(vadEnabled = it) }
                )
            }

            SectionCard(title = "3. LLM 后台静默精修 (OpenAI 兼容)") {
                SwitchRow(
                    title = "启用后台字幕精修",
                    subtitle = "每累计 3 句定稿自动校对同音错别字与专业术语",
                    checked = draft.llmEnabled,
                    onCheckedChange = { draft = draft.copy(llmEnabled = it) }
                )

                OutlinedTextField(
                    value = draft.llmBaseUrl,
                    onValueChange = { draft = draft.copy(llmBaseUrl = it) },
                    label = { Text("Base URL") },
                    placeholder = { Text(AppSettings.DEFAULT_LLM_BASE_URL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                SecretTextField(
                    value = draft.llmApiKey,
                    onValueChange = { draft = draft.copy(llmApiKey = it) },
                    label = "LLM API Key",
                    placeholder = "填入火山方舟或 OpenAI 兼容 API Key",
                    visible = showLlmSecret,
                    onToggleVisible = { showLlmSecret = !showLlmSecret }
                )

                OutlinedTextField(
                    value = draft.llmModel,
                    onValueChange = { draft = draft.copy(llmModel = it) },
                    label = { Text("模型名 / Endpoint ID") },
                    placeholder = { Text(AppSettings.DEFAULT_LLM_MODEL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        draft = draft.copy(
                            asrEndpoint = AppSettings.DEFAULT_ASR_ENDPOINT,
                            asrResourceId = AppSettings.DEFAULT_ASR_RESOURCE_ID,
                            asrEnableNonstream = true,
                            dspMaxGain = AppSettings.DEFAULT_DSP_MAX_GAIN,
                            dspNoiseGateRms = AppSettings.DEFAULT_DSP_NOISE_GATE_RMS,
                            dspTargetRms = AppSettings.DEFAULT_DSP_TARGET_RMS,
                            vadEnabled = true,
                            llmEnabled = true,
                            llmBaseUrl = AppSettings.DEFAULT_LLM_BASE_URL,
                            llmModel = AppSettings.DEFAULT_LLM_MODEL
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("恢复默认参数")
                }

                Button(
                    onClick = { viewModel.saveSettings(draft) },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("保存设置")
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    visible: Boolean,
    onToggleVisible: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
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
}
