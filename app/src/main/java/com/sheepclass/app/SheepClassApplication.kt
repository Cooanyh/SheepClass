package com.sheepclass.app

import android.app.Application
import com.sheepclass.app.asr.LocalModelManager
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.CostCategory
import com.sheepclass.app.data.UsageCostTracker
import com.sheepclass.app.data.db.SheepClassDatabase
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.ClassroomAiAssistant
import com.sheepclass.app.llm.LlmModelClient
import com.sheepclass.app.llm.OnlinePricingClient
import com.sheepclass.app.llm.TranscriptRefiner
import com.sheepclass.app.update.AppUpdateManager
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS) // WebSocket requires no read timeout
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    val llmOkHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(150, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val settingsRepository = SettingsRepository(application)

    private val database = SheepClassDatabase.getInstance(application)
    val classroomRepository = ClassroomRepository(database.classroomDao())
    val usageCostTracker = UsageCostTracker(classroomRepository, settingsRepository)

    private val transcriptRefiner = TranscriptRefiner(
        okHttpClient = llmOkHttpClient,
        onUsageRecorded = { settings, inputTokens, outputTokens ->
            val runtime = sessionController.runtimeState.value
            usageCostTracker.recordLlmUsage(
                category = CostCategory.REFINEMENT,
                sessionId = runtime.sessionId,
                sessionTitle = runtime.sessionTitle,
                settings = settings,
                inputTokens = inputTokens,
                outputTokens = outputTokens
            )
        }
    )
    val classroomAiAssistant = ClassroomAiAssistant(
        okHttpClient = llmOkHttpClient,
        onUsageRecorded = { category, settings, inputTokens, outputTokens ->
            val runtime = sessionController.runtimeState.value
            usageCostTracker.recordLlmUsage(
                category = category,
                sessionId = runtime.sessionId,
                sessionTitle = runtime.sessionTitle,
                settings = settings,
                inputTokens = inputTokens,
                outputTokens = outputTokens
            )
        }
    )
    val llmModelClient = LlmModelClient(llmOkHttpClient)
    val onlinePricingClient = OnlinePricingClient(llmOkHttpClient)
    val appUpdateManager = AppUpdateManager(llmOkHttpClient)
    val localModelManager = LocalModelManager(application.applicationContext, llmOkHttpClient)
    val isAppInForeground = MutableStateFlow(true)

    val sessionController: ClassroomSessionController = ClassroomSessionController(
        appContext = application.applicationContext,
        settingsRepository = settingsRepository,
        classroomRepository = classroomRepository,
        transcriptRefiner = transcriptRefiner,
        classroomAiAssistant = classroomAiAssistant,
        okHttpClient = okHttpClient,
        httpOkHttpClient = llmOkHttpClient,
        usageCostTracker = usageCostTracker,
        localModelManager = localModelManager
    )
}

class SheepClassApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
