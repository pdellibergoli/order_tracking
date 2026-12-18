package com.paccotrack.app.data.tracking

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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Connector for Ship24 Public Tracking API v1 (https://api.ship24.com/public/v1/trackers/track).
 */
class Ship24Provider(
    private val httpClient: OkHttpClient,
    private val apiKeyProvider: suspend () -> String,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : TrackingProvider {

    override val id: String = "ship24"
    override val displayName: String = "Ship24 API"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult =
        withContext(Dispatchers.IO) {
            val apiKey = apiKeyProvider().trim()
            if (apiKey.isBlank()) {
                return@withContext TrackingFetchResult.NotSupported("API key Ship24 non configurata")
            }

            try {
                val payload = buildJsonObject {
                    put("trackingNumber", JsonPrimitive(request.trackingNumber))
                    request.courier.ship24Code?.let { code ->
                        put("courierCode", buildJsonArray { add(JsonPrimitive(code)) })
                    }
                }

                val httpReq = Request.Builder()
                    .url("https://api.ship24.com/public/v1/trackers/track")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(httpReq).execute().use { response ->
                    if (response.code == 401 || response.code == 403) {
                        return@withContext TrackingFetchResult.Failure(
                            message = "API key Ship24 non valida o scaduta.",
                            isAuthError = true
                        )
                    }
                    if (response.code == 429) {
                        return@withContext TrackingFetchResult.Failure(
                            message = "Limite richieste Ship24 raggiunto.",
                            isRateLimited = true
                        )
                    }
                    if (!response.isSuccessful) {
                        return@withContext TrackingFetchResult.Failure("Errore Ship24 HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    parseShip24Response(body)
                }
            } catch (e: Exception) {
                TrackingFetchResult.Failure("Errore Ship24: ${e.localizedMessage ?: "connessione fallita"}")
            }
        }

    internal fun parseShip24Response(responseBody: String): TrackingFetchResult {
        val root = json.parseToJsonElement(responseBody).jsonObject
        val trackings = root["data"]?.jsonObject?.get("trackings")?.jsonArray
        val first = trackings?.firstOrNull()?.jsonObject
            ?: return TrackingFetchResult.Failure("Ship24 non ha ancora trovato eventi per questo codice.")

        val shipment = first["shipment"]?.jsonObject
        val milestone = shipment?.get("statusMilestone")?.jsonPrimitive?.contentOrNull
        val etaRaw = shipment?.get("delivery")?.jsonObject?.get("estimatedDeliveryDate")?.jsonPrimitive?.contentOrNull
        val etaMs = TrackingDateParser.parseToEpochMs(etaRaw)

        val eventsArray = first["events"]?.jsonArray ?: JsonArray(emptyList())
        val events = eventsArray.mapNotNull { elem ->
            val obj = elem.jsonObject
            val desc = obj["status"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val occurred = obj["occurrenceDatetime"]?.jsonPrimitive?.contentOrNull
            val loc = obj["location"]?.jsonPrimitive?.contentOrNull
            val evMilestone = obj["statusMilestone"]?.jsonPrimitive?.contentOrNull
            RawTrackingEvent(
                timestampEpochMs = TrackingDateParser.parseToEpochMs(occurred) ?: System.currentTimeMillis(),
                description = desc,
                location = loc?.takeIf { it.isNotBlank() },
                status = mapMilestone(evMilestone, desc)
            )
        }.sortedByDescending { it.timestampEpochMs }

        val mappedStatus = mapMilestone(milestone, events.firstOrNull()?.description)
        val detail = events.firstOrNull()?.description ?: mappedStatus.labelIt
        val lastLocation = events.firstOrNull { !it.location.isNullOrBlank() }?.location

        return TrackingFetchResult.Success(
            status = mappedStatus,
            statusDetail = detail,
            lastLocation = lastLocation,
            estimatedDeliveryEpochMs = etaMs,
            events = events,
            providerName = displayName
        )
    }

    private fun mapMilestone(milestone: String?, desc: String?): ShipmentStatus {
        val m = milestone.orEmpty().lowercase()
        val d = desc.orEmpty().lowercase()
        return when {
            m == "delivered" || d.contains("delivered") || d.contains("consegnat") -> ShipmentStatus.DELIVERED
            m == "out_for_delivery" || d.contains("out for delivery") || d.contains("in consegna") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            m == "available_for_pickup" || d.contains("pickup") || d.contains("ritiro") ->
                ShipmentStatus.READY_FOR_PICKUP
            m == "exception" || m == "failed_attempt" -> ShipmentStatus.EXCEPTION
            m == "in_transit" -> ShipmentStatus.IN_TRANSIT
            m == "info_received" -> ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.PENDING
        }
    }
}
