package com.paccotrack.app.data.repository

import com.paccotrack.app.data.amazon.ImportedAmazonOrder
import com.paccotrack.app.data.local.ParcelDao
import com.paccotrack.app.data.local.ParcelEntity
import com.paccotrack.app.data.local.TrackingEventEntity
import com.paccotrack.app.data.settings.SettingsRepository
import com.paccotrack.app.data.tracking.RawTrackingEvent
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

data class AmazonImportSummary(
    val addedCount: Int,
    val updatedCount: Int,
    val notifications: List<ParcelUpdateNotification>
)

class ParcelRepository(
    private val parcelDao: ParcelDao,
    private val settingsRepository: SettingsRepository,
    private val orchestrator: TrackingProviderOrchestrator
) {

    private val amazonOrderIdRegex = Regex("^\\d{3}-?\\d{7}-?\\d{7}$")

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
        manualEtaEpochMs: Long? = null,
        customTrackingUrl: String? = null,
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
                estimatedDeliveryEpochMs = manualEtaEpochMs,
                createdAtEpochMs = now,
                isDemo = effectiveDemo,
                demoStage = initialDemoStage,
                customTrackingUrl = customTrackingUrl?.trim()?.takeIf { it.isNotBlank() }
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

        // Account-protected Amazon retail orders are refreshed interactively via Amazon.it WebView
        if (!entity.isDemo &&
            entity.courierCode == Courier.AMAZON.code &&
            amazonOrderIdRegex.matches(entity.trackingNumber)
        ) {
            return RefreshParcelResult(
                parcelId = parcelId,
                succeeded = true,
                errorMessage = "Usa 'Aggiorna da Amazon.it' per sincronizzare questo ordine dal tuo account."
            )
        }
        val previousStatus = ShipmentStatus.fromCode(entity.status)
        val existingHashes = record.events.map { it.eventHash }.toSet()
        val existingSemanticKeys = record.events.map {
            "${ShipmentStatus.fromCode(it.statusCode).name}|${it.description.trim().lowercase()}|${it.location.orEmpty().trim().lowercase()}"
        }.toSet()
        val settings = settingsRepository.getCurrentSettings()

        val result = orchestrator.fetch(
            request = TrackingRequest(
                trackingNumber = entity.trackingNumber,
                courier = Courier.fromCode(entity.courierCode),
                isDemo = entity.isDemo,
                demoStage = entity.demoStage,
                advanceDemoStage = advanceDemoStage,
                anchorEpochMs = entity.createdAtEpochMs
            ),
            settings = settings
        )

        val now = System.currentTimeMillis()
        return when (result) {
            is TrackingFetchResult.Success -> {
                val genuinelyNewEvents = result.events
                    .filter { raw ->
                        raw.computeHash() !in existingHashes &&
                            raw.semanticKey() !in existingSemanticKeys
                    }
                    .map { raw ->
                        TrackingEventEntity(
                            parcelId = parcelId,
                            timestampEpochMs = raw.timestampEpochMs,
                            description = raw.description,
                            location = raw.location,
                            statusCode = raw.status.name,
                            eventHash = raw.computeHash()
                        )
                    }

                if (genuinelyNewEvents.isNotEmpty()) {
                    parcelDao.insertEvents(genuinelyNewEvents)
                }

                val newestEventMs = result.events.maxOfOrNull { it.timestampEpochMs } ?: entity.lastEventEpochMs
                val deliveredNow = result.status == ShipmentStatus.DELIVERED
                val shouldAutoArchive = deliveredNow && settings.autoArchiveDelivered && !entity.isArchived
                val resolvedCourierCode = result.detectedCourier?.code ?: entity.courierCode
                val resolvedLocation = result.lastLocation ?: entity.lastLocation

                val currentFingerprint = computeStateFingerprint(
                    status = result.status,
                    statusDetail = result.statusDetail,
                    lastLocation = resolvedLocation
                )
                val previousFingerprint = entity.lastNotifiedKey
                    ?: if (previousStatus != ShipmentStatus.PENDING) {
                        computeStateFingerprint(previousStatus, entity.statusDetail, entity.lastLocation)
                    } else {
                        null
                    }

                val statusChanged = previousStatus != result.status
                val stateIsNew = currentFingerprint != previousFingerprint
                val hadBaseline = existingHashes.isNotEmpty() || previousStatus != ShipmentStatus.PENDING
                val hasMeaningfulUpdate = hadBaseline && stateIsNew && (statusChanged || genuinelyNewEvents.isNotEmpty())

                val shouldNotify = emitUpdate && hasMeaningfulUpdate && !entity.notificationsMuted
                val nextNotifiedKey = if (!emitUpdate || shouldNotify || entity.lastNotifiedKey == null) {
                    currentFingerprint
                } else {
                    entity.lastNotifiedKey
                }

                val updated = entity.copy(
                    courierCode = resolvedCourierCode,
                    status = result.status.name,
                    statusDetail = result.statusDetail,
                    lastLocation = resolvedLocation,
                    estimatedDeliveryEpochMs = result.estimatedDeliveryEpochMs ?: entity.estimatedDeliveryEpochMs,
                    lastEventEpochMs = newestEventMs,
                    lastCheckedEpochMs = now,
                    deliveredAtEpochMs = if (deliveredNow) (entity.deliveredAtEpochMs ?: newestEventMs ?: now) else entity.deliveredAtEpochMs,
                    isArchived = if (shouldAutoArchive) true else entity.isArchived,
                    demoStage = result.nextDemoStage ?: entity.demoStage,
                    lastError = null,
                    lastNotifiedKey = nextNotifiedKey
                )
                parcelDao.updateParcel(updated)

                val notification = if (shouldNotify) {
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

    suspend fun updateParcelMetadata(
        parcelId: Long,
        title: String,
        notes: String,
        courier: Courier,
        estimatedDeliveryEpochMs: Long?,
        customTrackingUrl: String?
    ) {
        parcelDao.updateMetadata(
            parcelId = parcelId,
            title = title.trim(),
            notes = notes.trim(),
            courierCode = courier.code,
            estimatedDeliveryEpochMs = estimatedDeliveryEpochMs,
            customTrackingUrl = customTrackingUrl?.trim()?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Imports or updates orders extracted from a logged-in Amazon.it WebView session.
     * Existing orders are updated in place (emitting notifications if their status changed).
     */
    suspend fun upsertAmazonOrders(orders: List<ImportedAmazonOrder>): AmazonImportSummary {
        val settings = settingsRepository.getCurrentSettings()
        val now = System.currentTimeMillis()
        var added = 0
        var updated = 0
        val notifications = mutableListOf<ParcelUpdateNotification>()

        for (order in orders) {
            val normalizedTracking = if (amazonOrderIdRegex.matches(order.trackingNumber)) {
                order.trackingNumber.trim()
            } else {
                CourierDetector.normalize(order.trackingNumber)
            }
            if (normalizedTracking.length < 5) continue

            val existing = parcelDao.findByTrackingNumber(normalizedTracking)
                ?: parcelDao.findByTrackingNumber(order.orderId.trim())

            val rawEvent = RawTrackingEvent(
                timestampEpochMs = now,
                description = order.statusText,
                location = "Amazon.it",
                status = order.status
            )

            if (existing == null) {
                val shouldArchive = order.isDelivered && settings.autoArchiveDelivered
                val initialFingerprint = computeStateFingerprint(order.status, order.statusText, "Amazon.it")
                val parcelId = parcelDao.insertParcel(
                    ParcelEntity(
                        trackingNumber = normalizedTracking,
                        courierCode = order.courier.code,
                        title = order.title,
                        notes = "Ordine Amazon.it #${order.orderId}",
                        status = order.status.name,
                        statusDetail = order.statusText,
                        lastLocation = "Amazon.it",
                        estimatedDeliveryEpochMs = order.estimatedDeliveryEpochMs,
                        lastEventEpochMs = now,
                        lastCheckedEpochMs = now,
                        createdAtEpochMs = now,
                        deliveredAtEpochMs = if (order.isDelivered) now else null,
                        isArchived = shouldArchive,
                        isDemo = false,
                        customTrackingUrl = order.trackingUrl,
                        lastNotifiedKey = initialFingerprint
                    )
                )
                parcelDao.insertEvents(
                    listOf(
                        TrackingEventEntity(
                            parcelId = parcelId,
                            timestampEpochMs = now,
                            description = order.statusText,
                            location = "Amazon.it",
                            statusCode = order.status.name,
                            eventHash = rawEvent.computeHash()
                        )
                    )
                )
                added++
                // If a real non-orderId tracking number was extracted, try enriching events right away
                if (!amazonOrderIdRegex.matches(normalizedTracking) && order.courier != Courier.AMAZON) {
                    refreshParcel(parcelId, emitUpdate = false)
                }
            } else {
                val prevStatus = ShipmentStatus.fromCode(existing.status)
                val currentFingerprint = computeStateFingerprint(order.status, order.statusText, "Amazon.it")
                val previousFingerprint = existing.lastNotifiedKey
                    ?: computeStateFingerprint(prevStatus, existing.statusDetail, existing.lastLocation)
                val stateChanged = currentFingerprint != previousFingerprint
                val shouldArchive = order.isDelivered && settings.autoArchiveDelivered && !existing.isArchived

                val updatedEntity = existing.copy(
                    trackingNumber = if (!amazonOrderIdRegex.matches(normalizedTracking)) normalizedTracking else existing.trackingNumber,
                    courierCode = if (order.courier != Courier.AMAZON) order.courier.code else existing.courierCode,
                    title = existing.title.ifBlank { order.title },
                    status = order.status.name,
                    statusDetail = order.statusText,
                    estimatedDeliveryEpochMs = order.estimatedDeliveryEpochMs ?: existing.estimatedDeliveryEpochMs,
                    lastEventEpochMs = if (stateChanged) now else existing.lastEventEpochMs,
                    lastCheckedEpochMs = now,
                    deliveredAtEpochMs = if (order.isDelivered) (existing.deliveredAtEpochMs ?: now) else existing.deliveredAtEpochMs,
                    isArchived = if (shouldArchive) true else existing.isArchived,
                    customTrackingUrl = order.trackingUrl ?: existing.customTrackingUrl,
                    lastError = null,
                    lastNotifiedKey = if (stateChanged || existing.lastNotifiedKey == null) currentFingerprint else existing.lastNotifiedKey
                )
                parcelDao.updateParcel(updatedEntity)

                if (stateChanged) {
                    parcelDao.insertEvents(
                        listOf(
                            TrackingEventEntity(
                                parcelId = existing.id,
                                timestampEpochMs = now,
                                description = order.statusText,
                                location = "Amazon.it",
                                statusCode = order.status.name,
                                eventHash = rawEvent.computeHash()
                            )
                        )
                    )
                    if (!existing.notificationsMuted) {
                        notifications += ParcelUpdateNotification(
                            parcelId = existing.id,
                            parcelTitle = updatedEntity.title.ifBlank { order.title },
                            trackingNumber = updatedEntity.trackingNumber,
                            courier = Courier.fromCode(updatedEntity.courierCode),
                            previousStatus = prevStatus,
                            newStatus = order.status,
                            latestEventDescription = order.statusText,
                            latestLocation = "Amazon.it"
                        )
                    }
                }
                updated++
            }
        }

        return AmazonImportSummary(addedCount = added, updatedCount = updated, notifications = notifications)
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

    companion object {
        fun computeStateFingerprint(
            status: ShipmentStatus,
            statusDetail: String,
            lastLocation: String?
        ): String = listOf(
            status.name,
            statusDetail.trim().lowercase().replace(Regex("\\s+"), " "),
            lastLocation.orEmpty().trim().lowercase().replace(Regex("\\s+"), " ")
        ).joinToString("|")
    }
}
