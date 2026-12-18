package com.paccotrack.app.domain.model

data class TrackingEvent(
    val id: Long = 0,
    val parcelId: Long = 0,
    val timestampEpochMs: Long,
    val description: String,
    val location: String? = null,
    val status: ShipmentStatus = ShipmentStatus.IN_TRANSIT,
    val eventHash: String
)

data class Parcel(
    val id: Long = 0,
    val trackingNumber: String,
    val courier: Courier,
    val title: String,
    val notes: String = "",
    val status: ShipmentStatus = ShipmentStatus.PENDING,
    val statusDetail: String = "",
    val lastLocation: String? = null,
    val estimatedDeliveryEpochMs: Long? = null,
    val lastEventEpochMs: Long? = null,
    val lastCheckedEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val deliveredAtEpochMs: Long? = null,
    val isArchived: Boolean = false,
    val notificationsMuted: Boolean = false,
    val isDemo: Boolean = false,
    val demoStage: Int = 0,
    val lastError: String? = null,
    val customTrackingUrl: String? = null,
    val events: List<TrackingEvent> = emptyList()
) {
    val displayTitle: String
        get() = title.ifBlank { "${courier.displayName} • $trackingNumber" }

    val effectiveTrackingUrl: String
        get() = customTrackingUrl?.takeIf { it.isNotBlank() } ?: courier.trackingUrl(trackingNumber)
}

enum class SuggestionConfidence(val labelIt: String, val score: Int) {
    HIGH("Alta", 3),
    MEDIUM("Media", 2),
    LOW("Possibile", 1)
}

data class CourierSuggestion(
    val courier: Courier,
    val confidence: SuggestionConfidence,
    val reason: String
)

data class ParcelUpdateNotification(
    val parcelId: Long,
    val parcelTitle: String,
    val trackingNumber: String,
    val courier: Courier,
    val previousStatus: ShipmentStatus,
    val newStatus: ShipmentStatus,
    val latestEventDescription: String,
    val latestLocation: String?
)
