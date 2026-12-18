package com.paccotrack.app

import android.app.Application
import android.content.Context
import com.paccotrack.app.data.local.AppDatabase
import com.paccotrack.app.data.repository.ParcelRepository
import com.paccotrack.app.data.settings.SettingsRepository
import com.paccotrack.app.data.tracking.DhlOfficialProvider
import com.paccotrack.app.data.tracking.DirectCourierProvider
import com.paccotrack.app.data.tracking.SeventeenTrackProvider
import com.paccotrack.app.data.tracking.Ship24Provider
import com.paccotrack.app.data.tracking.TrackingProviderOrchestrator
import com.paccotrack.app.notifications.NotificationHelper
import com.paccotrack.app.update.AppUpdateManager
import com.paccotrack.app.worker.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    val settingsRepository = SettingsRepository(context)
    val database = AppDatabase.create(context)

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val seventeenTrackProvider = SeventeenTrackProvider(
        httpClient = httpClient,
        apiKeyProvider = { settingsRepository.getCurrentSettings().seventeenTrackApiKey }
    )

    private val ship24Provider = Ship24Provider(
        httpClient = httpClient,
        apiKeyProvider = { settingsRepository.getCurrentSettings().ship24ApiKey }
    )

    private val dhlOfficialProvider = DhlOfficialProvider(
        httpClient = httpClient,
        apiKeyProvider = { settingsRepository.getCurrentSettings().dhlApiKey }
    )

    private val directCourierProvider = DirectCourierProvider(httpClient = httpClient)

    val orchestrator = TrackingProviderOrchestrator(
        seventeenTrackProvider = seventeenTrackProvider,
        ship24Provider = ship24Provider,
        directCourierProvider = directCourierProvider,
        dhlOfficialProvider = dhlOfficialProvider
    )

    val parcelRepository = ParcelRepository(
        parcelDao = database.parcelDao(),
        settingsRepository = settingsRepository,
        orchestrator = orchestrator
    )

    val appUpdateManager = AppUpdateManager(
        context = context.applicationContext,
        httpClient = httpClient
    )
}

class PaccoTrackApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)

        appScope.launch {
            val settings = container.settingsRepository.getCurrentSettings()
            SyncScheduler.schedule(this@PaccoTrackApplication, settings.syncIntervalMinutes)
        }
    }
}
