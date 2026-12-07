package com.sheepclass.app

import android.app.Application
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.db.SheepClassDatabase
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.TranscriptRefiner
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS) // WebSocket requires no read timeout
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    val llmOkHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    val settingsRepository = SettingsRepository(application)

    private val database = SheepClassDatabase.getInstance(application)
    val classroomRepository = ClassroomRepository(database.classroomDao())

    private val transcriptRefiner = TranscriptRefiner(llmOkHttpClient)

    val sessionController = ClassroomSessionController(
        appContext = application.applicationContext,
        settingsRepository = settingsRepository,
        classroomRepository = classroomRepository,
        transcriptRefiner = transcriptRefiner,
        okHttpClient = okHttpClient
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
