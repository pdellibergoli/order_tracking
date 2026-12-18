package com.paccotrack.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.paccotrack.app.AppContainer
import com.paccotrack.app.data.amazon.ImportedAmazonOrder
import com.paccotrack.app.data.repository.AddParcelResult
import com.paccotrack.app.data.settings.UserSettings
import com.paccotrack.app.data.tracking.AggregatorType
import com.paccotrack.app.data.tracking.TrackingProviderMode
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.notifications.NotificationHelper
import com.paccotrack.app.update.AppUpdateInfo
import com.paccotrack.app.update.UpdateCheckResult
import com.paccotrack.app.worker.SyncScheduler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class ParcelFilterState(
    val query: String = "",
    val selectedCourier: Courier? = null,
    val selectedStatus: ShipmentStatus? = null
)

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedApkFile: File? = null,
    val needsInstallPermission: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModel() {

    private val parcelRepository = container.parcelRepository
    private val settingsRepository = container.settingsRepository
    private val appUpdateManager = container.appUpdateManager

    private val _activeFilter = MutableStateFlow(ParcelFilterState())
    val activeFilter: StateFlow<ParcelFilterState> = _activeFilter.asStateFlow()

    private val _archiveFilter = MutableStateFlow(ParcelFilterState())
    val archiveFilter: StateFlow<ParcelFilterState> = _archiveFilter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _updateState = MutableStateFlow(AppUpdateUiState())
    val updateState: StateFlow<AppUpdateUiState> = _updateState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    private var hasCheckedUpdateOnLaunch = false
    private var lastAutoRefreshMs: Long = 0L

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    val allActiveParcels: StateFlow<List<Parcel>> = parcelRepository.observeActiveParcels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredActiveParcels: StateFlow<List<Parcel>> = combine(
        allActiveParcels,
        _activeFilter
    ) { parcels, filter ->
        applyFilter(parcels, filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allArchivedParcels: StateFlow<List<Parcel>> = parcelRepository.observeArchivedParcels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredArchivedParcels: StateFlow<List<Parcel>> = combine(
        allArchivedParcels,
        _archiveFilter
    ) { parcels, filter ->
        applyFilter(parcels, filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeParcel(parcelId: Long): StateFlow<Parcel?> =
        parcelRepository.observeParcel(parcelId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // --- In-App Auto-Updater (GitHub Releases) ---

    fun checkForAppUpdate(manual: Boolean = false) {
        if (!manual && hasCheckedUpdateOnLaunch) return
        if (_updateState.value.isChecking || _updateState.value.isDownloading) return

        if (!manual) hasCheckedUpdateOnLaunch = true
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(isChecking = true, errorMessage = null)
            when (val res = appUpdateManager.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _updateState.value = AppUpdateUiState(
                        isChecking = false,
                        availableUpdate = res.info
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateState.value = _updateState.value.copy(isChecking = false)
                    if (manual) {
                        _snackbarMessages.tryEmit("L'app è già aggiornata (v${res.currentVersion}).")
                    }
                }
                is UpdateCheckResult.Error -> {
                    _updateState.value = _updateState.value.copy(isChecking = false)
                    if (manual) {
                        _snackbarMessages.tryEmit(res.message)
                    }
                }
            }
        }
    }

    fun startUpdateDownloadAndInstall() {
        val info = _updateState.value.availableUpdate ?: return
        if (_updateState.value.isDownloading) return

        // If already downloaded in this session, trigger installer directly
        val existingFile = _updateState.value.downloadedApkFile
        if (existingFile != null && existingFile.exists()) {
            triggerApkInstaller(existingFile)
            return
        }

        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(
                isDownloading = true,
                downloadProgress = 0f,
                errorMessage = null,
                needsInstallPermission = false
            )
            val result = appUpdateManager.downloadApk(info) { progress ->
                _updateState.value = _updateState.value.copy(downloadProgress = progress)
            }
            result.fold(
                onSuccess = { apkFile ->
                    _updateState.value = _updateState.value.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApkFile = apkFile
                    )
                    triggerApkInstaller(apkFile)
                },
                onFailure = { err ->
                    _updateState.value = _updateState.value.copy(
                        isDownloading = false,
                        errorMessage = err.localizedMessage ?: "Download fallito."
                    )
                }
            )
        }
    }

    fun resumePendingInstallIfPermitted() {
        val state = _updateState.value
        val file = state.downloadedApkFile ?: return
        if (state.needsInstallPermission && file.exists() && appUpdateManager.canInstallPackages()) {
            _updateState.value = state.copy(needsInstallPermission = false)
            triggerApkInstaller(file)
        }
    }

    private fun triggerApkInstaller(apkFile: File) {
        if (!appUpdateManager.canInstallPackages()) {
            _updateState.value = _updateState.value.copy(needsInstallPermission = true)
            runCatching {
                appContext.startActivity(appUpdateManager.buildInstallPermissionIntent())
            }.onFailure {
                _snackbarMessages.tryEmit("Abilita 'Installa app sconosciute' per PaccoTrack nelle impostazioni Android.")
            }
            return
        }

        runCatching {
            appContext.startActivity(appUpdateManager.buildInstallApkIntent(apkFile))
        }.onFailure { err ->
            _updateState.value = _updateState.value.copy(
                errorMessage = "Impossibile avviare l'installazione: ${err.localizedMessage ?: "errore"}"
            )
        }
    }

    fun dismissUpdateDialog() {
        if (_updateState.value.isDownloading) return
        _updateState.value = AppUpdateUiState()
    }

    // --- Filters ---

    fun updateActiveQuery(query: String) {
        _activeFilter.value = _activeFilter.value.copy(query = query)
    }

    fun updateActiveCourierFilter(courier: Courier?) {
        _activeFilter.value = _activeFilter.value.copy(
            selectedCourier = if (_activeFilter.value.selectedCourier == courier) null else courier
        )
    }

    fun updateActiveStatusFilter(status: ShipmentStatus?) {
        _activeFilter.value = _activeFilter.value.copy(
            selectedStatus = if (_activeFilter.value.selectedStatus == status) null else status
        )
    }

    fun clearActiveFilters() {
        _activeFilter.value = ParcelFilterState()
    }

    fun updateArchiveQuery(query: String) {
        _archiveFilter.value = _archiveFilter.value.copy(query = query)
    }

    fun updateArchiveCourierFilter(courier: Courier?) {
        _archiveFilter.value = _archiveFilter.value.copy(
            selectedCourier = if (_archiveFilter.value.selectedCourier == courier) null else courier
        )
    }

    // --- Parcel Operations ---

    fun addParcel(
        trackingNumber: String,
        courier: Courier,
        title: String,
        notes: String,
        manualEtaEpochMs: Long? = null,
        customTrackingUrl: String? = null,
        onAdded: (Long) -> Unit
    ) {
        viewModelScope.launch {
            when (
                val res = parcelRepository.addParcel(
                    rawTrackingNumber = trackingNumber,
                    courier = courier,
                    title = title,
                    notes = notes,
                    manualEtaEpochMs = manualEtaEpochMs,
                    customTrackingUrl = customTrackingUrl
                )
            ) {
                is AddParcelResult.Success -> {
                    _snackbarMessages.tryEmit("Spedizione aggiunta!")
                    onAdded(res.parcelId)
                }
                is AddParcelResult.Duplicate -> {
                    _snackbarMessages.tryEmit("Questo codice tracking è già presente nella lista.")
                    onAdded(res.existingParcelId)
                }
                is AddParcelResult.Invalid -> {
                    _snackbarMessages.tryEmit(res.message)
                }
            }
        }
    }

    fun importAmazonOrders(
        orders: List<ImportedAmazonOrder>,
        onCompleted: () -> Unit
    ) {
        viewModelScope.launch {
            val summary = parcelRepository.upsertAmazonOrders(orders)
            if (summary.notifications.isNotEmpty() && settings.value.notificationsEnabled) {
                NotificationHelper.notifyParcelUpdates(appContext, summary.notifications)
            }
            val msg = buildString {
                if (summary.addedCount > 0) append("${summary.addedCount} importati")
                if (summary.addedCount > 0 && summary.updatedCount > 0) append(", ")
                if (summary.updatedCount > 0) append("${summary.updatedCount} aggiornati")
                if (isEmpty()) append("Nessun ordine importato.")
                else append(" da Amazon.it!")
            }
            _snackbarMessages.tryEmit(msg)
            onCompleted()
        }
    }

    fun refreshOnAppOpen(minIntervalMs: Long = 120_000L) {
        if (_isRefreshing.value) return
        val now = System.currentTimeMillis()
        if (lastAutoRefreshMs > 0L && (now - lastAutoRefreshMs) < minIntervalMs) return

        viewModelScope.launch {
            val currentSettings = settingsRepository.getCurrentSettings()
            if (!currentSettings.autoRefreshOnOpen) return@launch

            lastAutoRefreshMs = System.currentTimeMillis()
            _isRefreshing.value = true
            try {
                val updates = parcelRepository.refreshAllActiveParcels()
                if (updates.isNotEmpty()) {
                    if (currentSettings.notificationsEnabled) {
                        NotificationHelper.notifyParcelUpdates(appContext, updates)
                    }
                    _snackbarMessages.tryEmit("${updates.size} spedizioni aggiornate!")
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun refreshAllActive() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            lastAutoRefreshMs = System.currentTimeMillis()
            _isRefreshing.value = true
            try {
                val updates = parcelRepository.refreshAllActiveParcels()
                if (updates.isNotEmpty() && settings.value.notificationsEnabled) {
                    NotificationHelper.notifyParcelUpdates(appContext, updates)
                }
                val msg = if (updates.isNotEmpty()) {
                    "${updates.size} spedizioni aggiornate!"
                } else {
                    "Tutte le spedizioni sono aggiornate."
                }
                _snackbarMessages.tryEmit(msg)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun refreshSingleParcel(parcelId: Long) {
        viewModelScope.launch {
            val res = parcelRepository.refreshParcel(parcelId)
            if (res.update != null && settings.value.notificationsEnabled) {
                NotificationHelper.notifyParcelUpdates(appContext, listOf(res.update))
                _snackbarMessages.tryEmit("Nuovo stato: ${res.update.newStatus.labelIt}")
            } else if (res.succeeded) {
                _snackbarMessages.tryEmit(res.errorMessage ?: "Tracking aggiornato.")
            } else {
                _snackbarMessages.tryEmit(res.errorMessage ?: "Impossibile aggiornare ora.")
            }
        }
    }

    fun setArchived(parcelId: Long, archived: Boolean) {
        viewModelScope.launch {
            parcelRepository.setArchived(parcelId, archived)
            _snackbarMessages.tryEmit(
                if (archived) "Spedizione spostata in Archivio." else "Spedizione ripristinata in In arrivo."
            )
        }
    }

    fun setNotificationsMuted(parcelId: Long, muted: Boolean) {
        viewModelScope.launch {
            parcelRepository.setNotificationsMuted(parcelId, muted)
            _snackbarMessages.tryEmit(
                if (muted) "Notifiche silenziate per questo pacco." else "Notifiche attivate per questo pacco."
            )
        }
    }

    fun updateParcelMetadata(
        parcelId: Long,
        title: String,
        notes: String,
        courier: Courier,
        estimatedDeliveryEpochMs: Long? = null,
        customTrackingUrl: String? = null
    ) {
        viewModelScope.launch {
            parcelRepository.updateParcelMetadata(
                parcelId = parcelId,
                title = title,
                notes = notes,
                courier = courier,
                estimatedDeliveryEpochMs = estimatedDeliveryEpochMs,
                customTrackingUrl = customTrackingUrl
            )
            if (com.paccotrack.app.data.tracking.DirectCourierProvider.isDhlSupplyChainUrl(customTrackingUrl)) {
                parcelRepository.refreshParcel(parcelId, emitUpdate = false)
                _snackbarMessages.tryEmit("Link DHL Supply Chain salvato e aggiornato!")
            } else {
                _snackbarMessages.tryEmit("Dettagli aggiornati.")
            }
        }
    }

    fun deleteParcel(parcelId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            parcelRepository.deleteParcel(parcelId)
            _snackbarMessages.tryEmit("Spedizione eliminata.")
            onDeleted()
        }
    }

    // --- Settings updates ---

    fun setProviderMode(mode: TrackingProviderMode) {
        viewModelScope.launch { settingsRepository.setProviderMode(mode) }
    }

    fun setAggregatorType(type: AggregatorType) {
        viewModelScope.launch { settingsRepository.setAggregatorType(type) }
    }

    fun setSeventeenTrackApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setSeventeenTrackApiKey(key)
            _snackbarMessages.tryEmit("API key 17TRACK salvata.")
        }
    }

    fun setShip24ApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setShip24ApiKey(key)
            _snackbarMessages.tryEmit("API key Ship24 salvata.")
        }
    }

    fun setDhlApiKey(key: String) {
        viewModelScope.launch {
            settingsRepository.setDhlApiKey(key)
            _snackbarMessages.tryEmit("DHL API Key salvata.")
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setNotificationsEnabled(enabled) }
    }

    fun setSyncIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.setSyncIntervalMinutes(minutes)
            SyncScheduler.schedule(appContext, minutes)
            val label = if (minutes <= 0) "disattivato" else "ogni $minutes min"
            _snackbarMessages.tryEmit("Controllo in background $label.")
        }
    }

    fun setAutoArchiveDelivered(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoArchiveDelivered(enabled) }
    }

    fun setAutoRefreshOnOpen(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoRefreshOnOpen(enabled) }
    }

    private fun applyFilter(parcels: List<Parcel>, filter: ParcelFilterState): List<Parcel> {
        val q = filter.query.trim().lowercase()
        return parcels.filter { parcel ->
            val matchesQuery = q.isEmpty() ||
                parcel.title.lowercase().contains(q) ||
                parcel.trackingNumber.lowercase().contains(q) ||
                parcel.notes.lowercase().contains(q) ||
                parcel.courier.displayName.lowercase().contains(q) ||
                parcel.statusDetail.lowercase().contains(q)
            val matchesCourier = filter.selectedCourier == null || parcel.courier == filter.selectedCourier
            val matchesStatus = filter.selectedStatus == null || parcel.status == filter.selectedStatus
            matchesQuery && matchesCourier && matchesStatus
        }
    }

    class Factory(
        private val appContext: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(appContext, container) as T
    }
}
