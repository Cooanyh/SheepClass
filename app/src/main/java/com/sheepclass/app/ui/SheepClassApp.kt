package com.sheepclass.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sheepclass.app.AppContainer
import com.sheepclass.app.ui.classroom.ClassroomScreen
import com.sheepclass.app.ui.classroom.ClassroomViewModel
import com.sheepclass.app.ui.history.HistoryScreen
import com.sheepclass.app.ui.history.HistoryViewModel
import com.sheepclass.app.ui.history.SessionDetailScreen
import com.sheepclass.app.ui.settings.SettingsScreen
import com.sheepclass.app.ui.settings.SettingsViewModel

private object Routes {
    const val CLASSROOM = "classroom"
    const val HISTORY = "history"
    const val SESSION_DETAIL = "session_detail/{sessionId}"
    const val SETTINGS = "settings"

    fun sessionDetail(sessionId: Long): String = "session_detail/$sessionId"
}

@Composable
fun SheepClassApp(container: AppContainer) {
    val navController = rememberNavController()
    val classroomVm: ClassroomViewModel = viewModel(factory = ClassroomViewModel.Factory(container))
    val historyVm: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory(container))
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container))

    val classroomUiState by classroomVm.uiState.collectAsState()

    NavHost(
        navController = navController,
        startDestination = Routes.CLASSROOM
    ) {
        composable(Routes.CLASSROOM) {
            ClassroomScreen(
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
                onClearError = classroomVm::clearError,
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }

        composable(Routes.HISTORY) {
            HistoryScreen(
                viewModel = historyVm,
                activeRecordingSessionId = classroomUiState.runtime.sessionId,
                isCurrentlyRecording = !classroomUiState.runtime.isIdle,
                onOpenSessionDetail = { id ->
                    navController.navigate(Routes.sessionDetail(id))
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.SESSION_DETAIL,
            arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
        ) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getLong("sessionId") ?: 0L
            SessionDetailScreen(
                sessionId = sessionId,
                viewModel = historyVm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = settingsVm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
