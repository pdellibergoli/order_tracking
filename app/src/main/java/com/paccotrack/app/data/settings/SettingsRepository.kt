package com.paccotrack.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.paccotrack.app.data.tracking.AggregatorType
import com.paccotrack.app.data.tracking.TrackingProviderMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "paccotrack_settings"
)

data class UserSettings(
    val providerMode: TrackingProviderMode = TrackingProviderMode.AUTO,
    val aggregatorType: AggregatorType = AggregatorType.SEVENTEEN_TRACK,
    val seventeenTrackApiKey: String = "",
    val ship24ApiKey: String = "",
    val demoFallbackEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 60, // 0 = disabled, otherwise >= 15
    val autoArchiveDelivered: Boolean = true,
    val autoRefreshOnOpen: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PROVIDER_MODE = stringPreferencesKey("provider_mode")
        val AGGREGATOR_TYPE = stringPreferencesKey("aggregator_type")
        val SEVENTEEN_TRACK_KEY = stringPreferencesKey("seventeen_track_api_key")
        val SHIP24_KEY = stringPreferencesKey("ship24_api_key")
        val DEMO_FALLBACK = booleanPreferencesKey("demo_fallback_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SYNC_INTERVAL_MINUTES = intPreferencesKey("sync_interval_minutes")
        val AUTO_ARCHIVE_DELIVERED = booleanPreferencesKey("auto_archive_delivered")
        val AUTO_REFRESH_ON_OPEN = booleanPreferencesKey("auto_refresh_on_open")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            providerMode = TrackingProviderMode.fromName(prefs[Keys.PROVIDER_MODE]),
            aggregatorType = AggregatorType.fromName(prefs[Keys.AGGREGATOR_TYPE]),
            seventeenTrackApiKey = prefs[Keys.SEVENTEEN_TRACK_KEY].orEmpty(),
            ship24ApiKey = prefs[Keys.SHIP24_KEY].orEmpty(),
            demoFallbackEnabled = prefs[Keys.DEMO_FALLBACK] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            syncIntervalMinutes = prefs[Keys.SYNC_INTERVAL_MINUTES] ?: 60,
            autoArchiveDelivered = prefs[Keys.AUTO_ARCHIVE_DELIVERED] ?: true,
            autoRefreshOnOpen = prefs[Keys.AUTO_REFRESH_ON_OPEN] ?: true
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun setProviderMode(mode: TrackingProviderMode) {
        context.settingsDataStore.edit { it[Keys.PROVIDER_MODE] = mode.name }
    }

    suspend fun setAggregatorType(type: AggregatorType) {
        context.settingsDataStore.edit { it[Keys.AGGREGATOR_TYPE] = type.name }
    }

    suspend fun setSeventeenTrackApiKey(key: String) {
        context.settingsDataStore.edit { it[Keys.SEVENTEEN_TRACK_KEY] = key.trim() }
    }

    suspend fun setShip24ApiKey(key: String) {
        context.settingsDataStore.edit { it[Keys.SHIP24_KEY] = key.trim() }
    }

    suspend fun setDemoFallbackEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DEMO_FALLBACK] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[Keys.SYNC_INTERVAL_MINUTES] = minutes }
    }

    suspend fun setAutoArchiveDelivered(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_ARCHIVE_DELIVERED] = enabled }
    }

    suspend fun setAutoRefreshOnOpen(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_REFRESH_ON_OPEN] = enabled }
    }
}
