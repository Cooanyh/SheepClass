package com.sheepclass.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sheepclass.app.ui.components.SheepRichText
import com.sheepclass.app.ui.theme.StatusError

@Composable
fun StartupAppUpdateDialog(
    uiState: AppUpdateUiState,
    onUpdateNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val release = uiState.availableRelease ?: return
    if (!uiState.showStartupDialog) return

    val context = LocalContext.current
    val isForce = release.isForceUpdate
    val isDownloading = uiState.isDownloading
    val isReadyToInstall = uiState.downloadedApkFile?.exists() == true

    AlertDialog(
        onDismissRequest = {
            if (!isForce && !isDownloading) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !isForce && !isDownloading,
            dismissOnClickOutside = !isForce && !isDownloading
        ),
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("发现新版本 v${release.versionName}", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "当前版本：v${uiState.currentVersionName} (${uiState.currentVersionCode})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isForce) {
                    Text(
                        text = "此版本为重要更新，建议更新后继续使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (isDownloading) {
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

                if (!uiState.statusMessage.isNullOrBlank() && uiState.isError) {
                    Text(
                        text = uiState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp, max = 240.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        SheepRichText(
                            markdown = release.changelog.ifBlank { "优化体验与已知问题修复。" }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isForce && !isDownloading) {
                    TextButton(onClick = onDismiss) {
                        Text("稍后再说", maxLines = 1, softWrap = false)
                    }
                }
                if (release.downloadUrl.isNotBlank()) {
                    Button(
                        enabled = !isDownloading,
                        onClick = onUpdateNow,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        val pct = (uiState.downloadProgress * 100).toInt().coerceIn(0, 100)
                        Text(
                            text = when {
                                isDownloading -> "下载中 $pct%"
                                isReadyToInstall -> "立即安装"
                                else -> "立即更新"
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else if (release.htmlUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                            }
                            onDismiss()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text("前往发布页", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    )
}
