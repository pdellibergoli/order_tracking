package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Connector for 17TRACK Tracking API v2.2 (https://api.17track.net/track/v2.2/).
 * Automatically registers tracking numbers before fetching info if needed.
 */
class SeventeenTrackProvider(
    private val httpClient: OkHttpClient,
    private val apiKeyProvider: suspend () -> String,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : TrackingProvider {

    override val id: String = "17track"
    override val displayName: String = "17TRACK API"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult =
        withContext(Dispatchers.IO) {
            val apiKey = apiKeyProvider().trim()
            if (apiKey.isBlank()) {
                return@withContext TrackingFetchResult.NotSupported("API key 17TRACK non configurata")
            }

            try {
                // Step 1: Query tracking info
                var trackInfo = queryTrackInfo(apiKey, request.trackingNumber, request.courier)

                // Step 2: If not yet registered on 17TRACK, register and query again
                if (trackInfo == null) {
                    registerTracking(apiKey, request.trackingNumber, request.courier)
                    trackInfo = queryTrackInfo(apiKey, request.trackingNumber, request.courier)
                }

                if (trackInfo == null) {
                    return@withContext TrackingFetchResult.Failure(
                        "Nessun dato ancora disponibile su 17TRACK per ${request.trackingNumber}. Riprova tra qualche minuto."
                    )
                }

                parseTrackInfo(trackInfo, request.courier)
            } catch (e: AuthException) {
                TrackingFetchResult.Failure(
                    message = "API key 17TRACK non valida o scaduta.",
                    isAuthError = true
                )
            } catch (e: RateLimitException) {
                TrackingFetchResult.Failure(
                    message = "Limite richieste 17TRACK raggiunto. Riprova più tardi.",
                    isRateLimited = true
                )
            } catch (e: Exception) {
                TrackingFetchResult.Failure(
                    message = "Errore 17TRACK: ${e.localizedMessage ?: "connessione fallita"}"
                )
            }
        }

    private fun registerTracking(apiKey: String, trackingNumber: String, courier: Courier) {
        val payload = buildJsonArray {
            add(
                buildJsonObject {
                    put("number", JsonPrimitive(trackingNumber))
                    courier.seventeenTrackCode?.let { put("carrier", JsonPrimitive(it)) }
                    put("auto_detection", JsonPrimitive(courier == Courier.OTHER))
                }
            )
        }
        executePost(apiKey, "https://api.17track.net/track/v2.2/register", payload.toString())
    }

    private fun queryTrackInfo(apiKey: String, trackingNumber: String, courier: Courier): JsonObject? {
        val payload = buildJsonArray {
            add(
                buildJsonObject {
                    put("number", JsonPrimitive(trackingNumber))
                    courier.seventeenTrackCode?.let { put("carrier", JsonPrimitive(it)) }
                }
            )
        }
        val responseBody = executePost(
            apiKey,
            "https://api.17track.net/track/v2.2/gettrackinfo",
            payload.toString()
        )
        val root = json.parseToJsonElement(responseBody).jsonObject
        val data = root["data"]?.jsonObject ?: return null
        val accepted = data["accepted"]?.jsonArray ?: return null
        return accepted.firstOrNull()?.jsonObject
    }

    private fun executePost(apiKey: String, url: String, body: String): String {
        val httpReq = Request.Builder()
            .url(url)
            .addHeader("17token", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(httpReq).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw AuthException()
            if (response.code == 429) throw RateLimitException()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }

    internal fun parseTrackInfo(item: JsonObject, fallbackCourier: Courier): TrackingFetchResult.Success {
        val carrierId = item["carrier"]?.jsonPrimitive?.intOrNull
        val detectedCourier = Courier.fromSeventeenTrackCode(carrierId) ?: fallbackCourier

        val trackInfo = item["track_info"]?.jsonObject
        val latestStatus = trackInfo?.get("latest_status")?.jsonObject
        val statusStr = latestStatus?.get("status")?.jsonPrimitive?.contentOrNull
        val subStatusStr = latestStatus?.get("sub_status")?.jsonPrimitive?.contentOrNull

        val timeMetrics = trackInfo?.get("time_metrics")?.jsonObject
        val etaObj = timeMetrics?.get("estimated_delivery_date")?.jsonObject
        val etaRaw = etaObj?.get("from")?.jsonPrimitive?.contentOrNull
            ?: etaObj?.get("to")?.jsonPrimitive?.contentOrNull
        val etaMs = TrackingDateParser.parseToEpochMs(etaRaw)

        val events = mutableListOf<RawTrackingEvent>()
        val providers = trackInfo?.get("tracking")?.jsonObject?.get("providers")?.jsonArray ?: JsonArray(emptyList())
        for (providerElem in providers) {
            val evArray = providerElem.jsonObject["events"]?.jsonArray ?: continue
            for (evElem in evArray) {
                val evObj = evElem.jsonObject
                val desc = evObj["description"]?.jsonPrimitive?.contentOrNull ?: continue
                val timeStr = evObj["time_iso"]?.jsonPrimitive?.contentOrNull
                    ?: evObj["time_utc"]?.jsonPrimitive?.contentOrNull
                    ?: evObj["time_raw"]?.jsonObject?.get("date")?.jsonPrimitive?.contentOrNull
                val location = evObj["location"]?.jsonPrimitive?.contentOrNull
                    ?: evObj["address"]?.jsonObject?.get("city")?.jsonPrimitive?.contentOrNull
                val stage = evObj["stage"]?.jsonPrimitive?.contentOrNull
                events += RawTrackingEvent(
                    timestampEpochMs = TrackingDateParser.parseToEpochMs(timeStr) ?: System.currentTimeMillis(),
                    description = desc,
                    location = location?.takeIf { it.isNotBlank() },
                    status = mapStatus(stage, desc)
                )
            }
        }

        val sortedEvents = events.sortedByDescending { it.timestampEpochMs }
        val mappedStatus = mapStatus(statusStr ?: subStatusStr, sortedEvents.firstOrNull()?.description)
        val detail = sortedEvents.firstOrNull()?.description ?: mappedStatus.labelIt
        val lastLocation = sortedEvents.firstOrNull { !it.location.isNullOrBlank() }?.location

        return TrackingFetchResult.Success(
            status = mappedStatus,
            statusDetail = detail,
            lastLocation = lastLocation,
            estimatedDeliveryEpochMs = etaMs,
            events = sortedEvents,
            detectedCourier = detectedCourier,
            providerName = displayName
        )
    }

    private fun mapStatus(rawStatus: String?, description: String?): ShipmentStatus {
        val s = rawStatus.orEmpty().lowercase()
        val d = description.orEmpty().lowercase()
        return when {
            s.contains("delivered") || d.contains("consegnat") -> ShipmentStatus.DELIVERED
            s.contains("outfordelivery") || s.contains("out_for_delivery") ||
                d.contains("in consegna") -> ShipmentStatus.OUT_FOR_DELIVERY
            s.contains("availableforpickup") || s.contains("pickup") ||
                d.contains("pronto per il ritiro") || d.contains("locker") -> ShipmentStatus.READY_FOR_PICKUP
            s.contains("exception") || s.contains("undelivered") || s.contains("alert") ||
                d.contains("giacenza") || d.contains("tentativo") -> ShipmentStatus.EXCEPTION
            s.contains("intransit") || s.contains("in_transit") || s.contains("transit") -> ShipmentStatus.IN_TRANSIT
            s.contains("inforeceived") || s.contains("info_received") -> ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.PENDING
        }
    }

    private class AuthException : Exception()
    private class RateLimitException : Exception()
}
