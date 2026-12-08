package com.sheepclass.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sheepclass.app.AppContainer
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.CostPricingCalculator
import com.sheepclass.app.ui.classroom.ClassroomScreen
import com.sheepclass.app.ui.classroom.ClassroomViewModel
import com.sheepclass.app.ui.components.DockItem
import com.sheepclass.app.ui.components.ModelSwitcherSheet
import com.sheepclass.app.ui.components.PulsingStatusDot
import com.sheepclass.app.ui.components.SheepFloatingDock
import com.sheepclass.app.ui.components.SheepMascot
import com.sheepclass.app.ui.components.resolveClassroomMascotState
import com.sheepclass.app.ui.cost.CostDetailsScreen
import com.sheepclass.app.ui.cost.CostViewModel
import com.sheepclass.app.ui.history.HistoryScreen
import com.sheepclass.app.ui.history.HistoryViewModel
import com.sheepclass.app.ui.history.SessionDetailScreen
import com.sheepclass.app.ui.qa.LiveQaScreen
import com.sheepclass.app.ui.settings.SettingsScreen
import com.sheepclass.app.ui.settings.SettingsViewModel
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.update.AppUpdateViewModel
import com.sheepclass.app.ui.update.StartupAppUpdateDialog

@Composable
fun SheepClassApp(container: AppContainer) {
    val classroomVm: ClassroomViewModel = viewModel(factory = ClassroomViewModel.Factory(container))
    val historyVm: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory(container))
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container))
    val costVm: CostViewModel = viewModel(factory = CostViewModel.Factory(container))
    val updateVm: AppUpdateViewModel = viewModel(factory = AppUpdateViewModel.Factory(container))

    val context = androidx.compose.ui.platform.LocalContext.current
    val classroomUiState by classroomVm.uiState.collectAsState()
    val probeState by settingsVm.probeState.collectAsState()
    val costUiState by costVm.uiState.collectAsState()
    val updateUiState by updateVm.uiState.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var detailSessionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showCostDetails by rememberSaveable { mutableStateOf(false) }
    var showModelSwitcher by remember { mutableStateOf(false) }

    BackHandler(enabled = showCostDetails || detailSessionId != null) {
        if (showCostDetails) {
            showCostDetails = false
        } else {
            detailSessionId = null
        }
    }

    val overlayKey = when {
        showCostDetails -> -1L
        detailSessionId != null -> detailSessionId!!
        else -> 0L
    }

    AnimatedContent(
        targetState = overlayKey,
        transitionSpec = {
            if (targetState != 0L) {
                (slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(220))) togetherWith
                    fadeOut(tween(180))
            } else {
                fadeIn(tween(220)) togetherWith
                    (slideOutHorizontally(tween(240)) { it / 4 } + fadeOut(tween(180)))
            }
        },
        label = "detailTransition"
    ) { activeOverlay ->
        if (activeOverlay == -1L) {
            CostDetailsScreen(
                viewModel = costVm,
                onBack = { showCostDetails = false }
            )
        } else if (activeOverlay > 0L) {
            SessionDetailScreen(
                sessionId = activeOverlay,
                viewModel = historyVm,
                activeModelBadge = classroomUiState.settings.activeLlmBadgeLabel(),
                hasValidModelCredentials = classroomUiState.settings.hasValidLlmCredentials(),
                onOpenModelSwitcher = { showModelSwitcher = true },
                onResumeRecordingSession = if (classroomUiState.runtime.isIdle) {
                    { id ->
                        classroomVm.resumeHistoricalSession(id) {
                            detailSessionId = null
                            selectedTab = 0
                        }
                    }
                } else {
                    null
                },
                onBack = { detailSessionId = null }
            )
        } else {
            val dockItems = remember(
                classroomUiState.teacherQuestions.size,
                classroomUiState.settings.hasValidAsrCredentials()
            ) {
                listOf(
                    DockItem(label = "课堂", icon = Icons.Rounded.Mic),
                    DockItem(
                        label = "问答",
                        icon = Icons.Rounded.Bolt,
                        badgeCount = classroomUiState.teacherQuestions.size
                    ),
                    DockItem(label = "笔记", icon = Icons.AutoMirrored.Rounded.MenuBook),
                    DockItem(
                        label = "设置",
                        icon = Icons.Rounded.Tune,
                        showDot = !classroomUiState.settings.hasValidAsrCredentials()
                    )
                )
            }

            val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val showMiniRecordingBar = classroomUiState.runtime.isRecording && selectedTab != 0 && !isImeVisible
            val offTabBottomPadding by animateDpAsState(
                targetValue = when {
                    isImeVisible -> 0.dp
                    showMiniRecordingBar -> 138.dp
                    else -> 90.dp
                },
                label = "offTabBottomPadding"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        (fadeIn(tween(200)) + scaleIn(initialScale = 0.985f, animationSpec = tween(200))) togetherWith
                            fadeOut(tween(140))
                    },
                    label = "dockTabTransition"
                ) { tab ->
                    when (tab) {
                        0 -> ClassroomScreen(
                            uiState = classroomUiState,
                            onStartRecording = classroomVm::startRecording,
                            onPauseRecording = classroomVm::pauseRecording,
                            onResumeRecording = classroomVm::resumeRecording,
                            onStopAndEndSession = classroomVm::stopAndEndSession,
                            onStartNewSession = classroomVm::startNewSession,
                            onRenameSession = classroomVm::renameSession,
                            onSaveContext = classroomVm::saveContext,
                            onExtractHotwords = classroomVm::extractHotwords,
                            onReadOutlineUri = classroomVm::readOutlineTextFromUri,
                            onToggleStar = classroomVm::toggleStar,
                            onUpdateSegmentTag = classroomVm::updateSegmentTag,
                            onRequestCatchup = classroomVm::requestRecentCatchup,
                            onDismissCatchup = classroomVm::dismissCatchup,
                            onApplyQuickTag = classroomVm::applyQuickTag,
                            onClearError = classroomVm::clearError,
                            onDismissQuestion = classroomVm::dismissActiveQuestion,
                            onOpenSessionDetail = { id -> detailSessionId = id },
                            onOpenQaTab = { selectedTab = 1 },
                            onOpenSettings = { selectedTab = 3 },
                            onOpenModelSwitcher = { showModelSwitcher = true }
                        )

                        1 -> LiveQaScreen(
                            classroomUiState = classroomUiState,
                            historyViewModel = historyVm,
                            bottomContentPadding = offTabBottomPadding,
                            onRequestCatchup = classroomVm::requestRecentCatchup,
                            onDismissCatchup = classroomVm::dismissCatchup,
                            onOpenSettings = { selectedTab = 3 },
                            onOpenModelSwitcher = { showModelSwitcher = true }
                        )

                        2 -> HistoryScreen(
                            viewModel = historyVm,
                            activeRecordingSessionId = classroomUiState.runtime.sessionId,
                            isCurrentlyRecording = !classroomUiState.runtime.isIdle,
                            showBackButton = false,
                            bottomContentPadding = offTabBottomPadding,
                            onOpenSessionDetail = { id -> detailSessionId = id }
                        )

                        else -> SettingsScreen(
                            viewModel = settingsVm,
                            showBackButton = false,
                            bottomContentPadding = offTabBottomPadding,
                            costSummaryText = "本月 ${CostPricingCalculator.formatCny(costUiState.monthCostCny)} · 累计 ${CostPricingCalculator.formatCny(costUiState.allTimeCostCny)}",
                            onOpenCostDetails = { showCostDetails = true },
                            updateUiState = updateUiState,
                            onCheckForUpdate = { updateVm.checkForUpdate(isSilentStartup = false) },
                            onDownloadOrInstallUpdate = { updateVm.downloadAndInstall(context) },
                            onUpdateCustomManifestUrl = updateVm::updateCustomManifestUrl
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    AnimatedVisibility(visible = showMiniRecordingBar) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { selectedTab = 0 },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SheepMascot(
                                        state = resolveClassroomMascotState(
                                            runtime = classroomUiState.runtime,
                                            hasSegments = classroomUiState.segments.isNotEmpty()
                                        ),
                                        audioLevel = classroomUiState.audioLevel,
                                        showSoundwave = false,
                                        interactive = false,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    PulsingStatusDot(color = StatusConnected, active = true, size = 7.dp)
                                    Text(
                                        text = "正在录音 · ${ClassroomRepository.formatDurationReadable(classroomUiState.runtime.elapsedMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Text(
                                    text = "返回课堂 →",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = !isImeVisible) {
                        SheepFloatingDock(
                            items = dockItems,
                            selectedIndex = selectedTab,
                            onSelect = { selectedTab = it }
                        )
                    }
                }
            }
        }
    }

    if (showModelSwitcher) {
        ModelSwitcherSheet(
            settings = classroomUiState.settings,
            probeState = probeState,
            onSwitchProvider = { providerId, modelOverride ->
                settingsVm.switchLlmProvider(providerId, modelOverride)
            },
            onSaveProviderConfig = { providerId, apiKey, model, baseUrl ->
                settingsVm.saveProviderConfig(providerId, apiKey, model, baseUrl)
            },
            onFetchModels = { providerId, baseUrl, apiKey, onLoaded ->
                settingsVm.fetchModels(providerId, baseUrl, apiKey, onLoaded)
            },
            onTestConnection = { baseUrl, apiKey, model ->
                settingsVm.testConnection(baseUrl, apiKey, model)
            },
            onClearProbeState = { settingsVm.clearProbeState() },
            onDismiss = { showModelSwitcher = false }
        )
    }

    StartupAppUpdateDialog(
        uiState = updateUiState,
        onUpdateNow = { updateVm.downloadAndInstall(context) },
        onDismiss = updateVm::dismissStartupDialog
    )
}
