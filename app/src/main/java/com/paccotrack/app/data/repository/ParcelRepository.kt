package com.paccotrack.app.data.repository

import com.paccotrack.app.data.local.ParcelDao
import com.paccotrack.app.data.local.ParcelEntity
import com.paccotrack.app.data.local.TrackingEventEntity
import com.paccotrack.app.data.settings.SettingsRepository
import com.paccotrack.app.data.tracking.TrackingFetchResult
import com.paccotrack.app.data.tracking.TrackingProviderMode
import com.paccotrack.app.data.tracking.TrackingProviderOrchestrator
import com.paccotrack.app.data.tracking.TrackingRequest
import com.paccotrack.app.domain.detection.CourierDetector
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ParcelUpdateNotification
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.domain.sorting.ParcelPriorityComparator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

sealed class AddParcelResult {
    data class Success(val parcelId: Long) : AddParcelResult()
    data class Duplicate(val existingParcelId: Long) : AddParcelResult()
    data class Invalid(val message: String) : AddParcelResult()
}

data class RefreshParcelResult(
    val parcelId: Long,
    val succeeded: Boolean,
    val update: ParcelUpdateNotification? = null,
    val errorMessage: String? = null
)

class ParcelRepository(
    private val parcelDao: ParcelDao,
    private val settingsRepository: SettingsRepository,
    private val orchestrator: TrackingProviderOrchestrator
) {

    fun observeActiveParcels(): Flow<List<Parcel>> =
        parcelDao.observeActiveParcels().map { list ->
            list.map { it.toDomain() }.sortedWith(ParcelPriorityComparator)
        }

    fun observeArchivedParcels(): Flow<List<Parcel>> =
        parcelDao.observeArchivedParcels().map { list ->
            list.map { it.toDomain() }.sortedWith(ParcelPriorityComparator)
        }

    fun observeParcel(parcelId: Long): Flow<Parcel?> =
        parcelDao.observeParcelById(parcelId).map { it?.toDomain() }

    suspend fun addParcel(
        rawTrackingNumber: String,
        courier: Courier,
        title: String,
        notes: String = "",
        isDemo: Boolean = false,
        initialDemoStage: Int = 1
    ): AddParcelResult {
        val normalized = CourierDetector.normalize(rawTrackingNumber)
        if (normalized.length < 5) {
            return AddParcelResult.Invalid("Inserisci un codice di tracciamento valido (almeno 5 caratteri).")
        }

        val existing = parcelDao.findByTrackingAndCourier(normalized, courier.code)
        if (existing != null) {
            return AddParcelResult.Duplicate(existing.id)
        }

        val settings = settingsRepository.getCurrentSettings()
        val effectiveDemo = isDemo || settings.providerMode == TrackingProviderMode.DEMO

        val now = System.currentTimeMillis()
        val id = parcelDao.insertParcel(
            ParcelEntity(
                trackingNumber = normalized,
                courierCode = courier.code,
                title = title.trim(),
                notes = notes.trim(),
                status = ShipmentStatus.PENDING.name,
                statusDetail = "Recupero aggiornamenti in corso...",
                createdAtEpochMs = now,
                isDemo = effectiveDemo,
                demoStage = initialDemoStage
            )
        )

        // Immediately fetch initial tracking data (suppress notification on initial add)
        refreshParcel(id, emitUpdate = false)
        return AddParcelResult.Success(id)
    }

    suspend fun refreshParcel(
        parcelId: Long,
        advanceDemoStage: Boolean = false,
        emitUpdate: Boolean = true
    ): RefreshParcelResult {
        val record = parcelDao.getParcelById(parcelId)
            ?: return RefreshParcelResult(parcelId, succeeded = false, errorMessage = "Pacco non trovato")

        val entity = record.parcel
        val previousStatus = ShipmentStatus.fromCode(entity.status)
        val existingHashes = parcelDao.getEventHashes(parcelId).toSet()
        val settings = settingsRepository.getCurrentSettings()

        val result = orchestrator.fetch(
            request = TrackingRequest(
                trackingNumber = entity.trackingNumber,
                courier = Courier.fromCode(entity.courierCode),
                isDemo = entity.isDemo,
                demoStage = entity.demoStage,
                advanceDemoStage = advanceDemoStage
            ),
            settings = settings
        )

        val now = System.currentTimeMillis()
        return when (result) {
            is TrackingFetchResult.Success -> {
                val eventEntities = result.events.map { raw ->
                    TrackingEventEntity(
                        parcelId = parcelId,
                        timestampEpochMs = raw.timestampEpochMs,
                        description = raw.description,
                        location = raw.location,
                        statusCode = raw.status.name,
                        eventHash = raw.computeHash()
                    )
                }

                val newEventCount = eventEntities.count { it.eventHash !in existingHashes }
                if (eventEntities.isNotEmpty()) {
                    parcelDao.insertEvents(eventEntities)
                }

                val newestEventMs = result.events.maxOfOrNull { it.timestampEpochMs } ?: entity.lastEventEpochMs
                val deliveredNow = result.status == ShipmentStatus.DELIVERED
                val shouldAutoArchive = deliveredNow && settings.autoArchiveDelivered && !entity.isArchived
                val resolvedCourierCode = result.detectedCourier?.code ?: entity.courierCode

                val updated = entity.copy(
                    courierCode = resolvedCourierCode,
                    status = result.status.name,
                    statusDetail = result.statusDetail,
                    lastLocation = result.lastLocation ?: entity.lastLocation,
                    estimatedDeliveryEpochMs = result.estimatedDeliveryEpochMs ?: entity.estimatedDeliveryEpochMs,
                    lastEventEpochMs = newestEventMs,
                    lastCheckedEpochMs = now,
                    deliveredAtEpochMs = if (deliveredNow) (entity.deliveredAtEpochMs ?: newestEventMs ?: now) else entity.deliveredAtEpochMs,
                    isArchived = if (shouldAutoArchive) true else entity.isArchived,
                    demoStage = result.nextDemoStage ?: entity.demoStage,
                    lastError = null
                )
                parcelDao.updateParcel(updated)

                val statusChanged = previousStatus != result.status
                val hasMeaningfulChange = (statusChanged || newEventCount > 0) &&
                    (existingHashes.isNotEmpty() || previousStatus != ShipmentStatus.PENDING)

                val notification = if (emitUpdate && hasMeaningfulChange && !entity.notificationsMuted) {
                    val domainTitle = entity.title.ifBlank {
                        "${Courier.fromCode(resolvedCourierCode).displayName} • ${entity.trackingNumber}"
                    }
                    ParcelUpdateNotification(
                        parcelId = parcelId,
                        parcelTitle = domainTitle,
                        trackingNumber = entity.trackingNumber,
                        courier = Courier.fromCode(resolvedCourierCode),
                        previousStatus = previousStatus,
                        newStatus = result.status,
                        latestEventDescription = result.statusDetail,
                        latestLocation = result.lastLocation
                    )
                } else {
                    null
                }

                RefreshParcelResult(
                    parcelId = parcelId,
                    succeeded = true,
                    update = notification
                )
            }

            is TrackingFetchResult.NotSupported -> {
                parcelDao.updateParcel(
                    entity.copy(
                        lastCheckedEpochMs = now,
                        lastError = result.reason
                    )
                )
                RefreshParcelResult(parcelId, succeeded = false, errorMessage = result.reason)
            }

            is TrackingFetchResult.Failure -> {
                parcelDao.updateParcel(
                    entity.copy(
                        lastCheckedEpochMs = now,
                        lastError = result.message
                    )
                )
                RefreshParcelResult(parcelId, succeeded = false, errorMessage = result.message)
            }
        }
    }

    suspend fun refreshAllActiveParcels(
        advanceDemoStages: Boolean = false
    ): List<ParcelUpdateNotification> {
        val active = parcelDao.getActiveParcelsSnapshot()
        val updates = mutableListOf<ParcelUpdateNotification>()
        for (item in active) {
            val res = refreshParcel(
                parcelId = item.parcel.id,
                advanceDemoStage = advanceDemoStages && item.parcel.isDemo,
                emitUpdate = true
            )
            res.update?.let { updates += it }
        }
        return updates
    }

    suspend fun setArchived(parcelId: Long, archived: Boolean) {
        parcelDao.setArchived(parcelId, archived)
    }

    suspend fun setNotificationsMuted(parcelId: Long, muted: Boolean) {
        parcelDao.setNotificationsMuted(parcelId, muted)
    }

    suspend fun updateParcelMetadata(parcelId: Long, title: String, notes: String, courier: Courier) {
        parcelDao.updateMetadata(parcelId, title.trim(), notes.trim(), courier.code)
    }

    suspend fun deleteParcel(parcelId: Long) {
        parcelDao.deleteParcelById(parcelId)
    }

    /**
     * Inserts a realistic set of Italian demo parcels covering all priority tiers
     * ("In consegna", "Pronto al ritiro", "Arriva domani", "In transito", "Consegnato")
     * so the user can immediately experience sorting, timelines, and notifications.
     */
    suspend fun seedDemoParcels(): Int {
        val samples = listOf(
            DemoSeed("1Z999AA10123456784", Courier.UPS, "Cuffie Sony WH-1000XM5", "Lasciare al portiere", 2),
            DemoSeed("641234567890123456789012", Courier.INPOST, "Scarpe running Nike", "Locker Via Torino", 2),
            DemoSeed("082194750123456", Courier.BRT, "Monitor 27\" 4K Dell", "Ufficio - 2° piano", 1),
            DemoSeed("MI482910384", Courier.GLS, "Caffè in grani 2kg", "", 1),
            DemoSeed("3UW8492018492", Courier.POSTE_ITALIANE, "Libri universitari", "Spedizione Crono", 0),
            DemoSeed("9283746510", Courier.DHL, "Tastiera meccanica", "Già consegnata ieri", 3)
        )

        var addedCount = 0
        for (s in samples) {
            val res = addParcel(
                rawTrackingNumber = s.code,
                courier = s.courier,
                title = s.title,
                notes = s.notes,
                isDemo = true,
                initialDemoStage = s.stage
            )
            if (res is AddParcelResult.Success) {
                addedCount++
            }
        }
        return addedCount
    }

    private data class DemoSeed(
        val code: String,
        val courier: Courier,
        val title: String,
        val notes: String,
        val stage: Int
    )
}
