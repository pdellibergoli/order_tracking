package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
        val providerName: String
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
    val customTrackingUrl: String? = null
)

interface TrackingProvider {
    val id: String
    val displayName: String
    suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult
}

enum class TrackingProviderMode(val labelIt: String, val descriptionIt: String) {
    AUTO(
        labelIt = "Automatico (Consigliato)",
        descriptionIt = "Usa l'API aggregatore se configurata, altrimenti i connettori diretti dei corrieri"
    ),
    AGGREGATOR_ONLY(
        labelIt = "Solo Aggregatore API",
        descriptionIt = "Usa esclusivamente 17TRACK o Ship24 (richiede API key)"
    ),
    DIRECT_ONLY(
        labelIt = "Solo Connettori Diretti",
        descriptionIt = "Interroga gli endpoint pubblici dei corrieri senza API key"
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

internal object TrackingDateParser {
    private val commonDateTimePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
    )

    fun parseToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()

        runCatching { return Instant.parse(cleaned).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }

        val zone = ZoneId.systemDefault()
        for (formatter in commonDateTimePatterns) {
            runCatching {
                val ldt = LocalDateTime.parse(cleaned, formatter)
                return ldt.atZone(zone).toInstant().toEpochMilli()
            }
        }

        runCatching {
            val ld = LocalDate.parse(cleaned.take(10), DateTimeFormatter.ISO_LOCAL_DATE)
            return ld.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        }

        return null
    }
}
