package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import java.security.MessageDigest

data class RawTrackingEvent(
    val timestampEpochMs: Long,
    val description: String,
    val location: String? = null,
    val status: ShipmentStatus = ShipmentStatus.IN_TRANSIT
) {
    fun semanticKey(): String =
        "${status.name}|${description.trim().lowercase()}|${location.orEmpty().trim().lowercase()}"

    fun computeHash(): String {
        val minuteBucket = timestampEpochMs / 60_000L
        val input = "$minuteBucket|${semanticKey()}"
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}

sealed class TrackingFetchResult {
    data class Success(
        val status: ShipmentStatus,
        val statusDetail: String,
        val lastLocation: String?,
        val estimatedDeliveryEpochMs: Long?,
        val events: List<RawTrackingEvent>,
        val detectedCourier: Courier? = null,
        val providerName: String,
        val nextDemoStage: Int? = null
    ) : TrackingFetchResult()

    data class NotSupported(val reason: String) : TrackingFetchResult()

    data class Failure(
        val message: String,
        val isAuthError: Boolean = false,
        val isRateLimited: Boolean = false
    ) : TrackingFetchResult()
}

data class TrackingRequest(
    val trackingNumber: String,
    val courier: Courier,
    val isDemo: Boolean = false,
    val demoStage: Int = 0,
    val advanceDemoStage: Boolean = false,
    val anchorEpochMs: Long = 0L
)

interface TrackingProvider {
    val id: String
    val displayName: String
    suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult
}

enum class TrackingProviderMode(val labelIt: String, val descriptionIt: String) {
    AUTO(
        labelIt = "Automatico (Consigliato)",
        descriptionIt = "Usa l'API aggregatore se configurata, poi connettori diretti e fallback Demo opzionale"
    ),
    AGGREGATOR_ONLY(
        labelIt = "Solo Aggregatore API",
        descriptionIt = "Usa esclusivamente 17TRACK o Ship24 (richiede API key)"
    ),
    DIRECT_ONLY(
        labelIt = "Solo Connettori Diretti",
        descriptionIt = "Interroga gli endpoint pubblici dei corrieri senza API key"
    ),
    DEMO(
        labelIt = "Modalità Demo",
        descriptionIt = "Simula spedizioni realistiche e aggiornamenti per testare subito l'app"
    );

    companion object {
        fun fromName(name: String?): TrackingProviderMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class AggregatorType(val labelIt: String) {
    SEVENTEEN_TRACK("17TRACK API v2.2"),
    SHIP24("Ship24 API v1");

    companion object {
        fun fromName(name: String?): AggregatorType =
            entries.firstOrNull { it.name == name } ?: SEVENTEEN_TRACK
    }
}
