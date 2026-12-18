package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Official DHL Shipment Tracking - Unified API connector
 * (https://api-eu.dhl.com/track/shipments, free API key from developer.dhl.com).
 */
class DhlOfficialProvider(
    private val httpClient: OkHttpClient,
    private val apiKeyProvider: suspend () -> String,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : TrackingProvider {

    override val id: String = "dhl_official"
    override val displayName: String = "DHL Official API"

    override suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult =
        withContext(Dispatchers.IO) {
            if (request.courier != Courier.DHL) {
                return@withContext TrackingFetchResult.NotSupported("Provider dedicato solo a DHL")
            }

            val apiKey = apiKeyProvider().trim()
            if (apiKey.isBlank()) {
                return@withContext TrackingFetchResult.NotSupported("DHL API Key non configurata")
            }

            try {
                val encoded = URLEncoder.encode(request.trackingNumber.trim(), "UTF-8")
                val url = "https://api-eu.dhl.com/track/shipments?trackingNumber=$encoded&language=it"
                val httpReq = Request.Builder()
                    .url(url)
                    .addHeader("DHL-API-Key", apiKey)
                    .addHeader("Accept", "application/json")
                    .get()
                    .build()

                httpClient.newCall(httpReq).execute().use { response ->
                    when (response.code) {
                        401, 403 -> return@withContext TrackingFetchResult.Failure(
                            message = "DHL API Key non valida o non ancora abilitata all'API 'Shipment Tracking - Unified'.",
                            isAuthError = true
                        )
                        404 -> return@withContext TrackingFetchResult.Failure(
                            message = "Spedizione DHL ${request.trackingNumber} non trovata (potrebbe non essere ancora registrata)."
                        )
                        429 -> return@withContext TrackingFetchResult.Failure(
                            message = "Limite giornaliero richieste DHL API raggiunto. Riprova più tardi.",
                            isRateLimited = true
                        )
                    }
                    if (!response.isSuccessful) {
                        return@withContext TrackingFetchResult.Failure("Errore DHL API HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    parseDhlResponse(body)
                }
            } catch (e: Exception) {
                TrackingFetchResult.Failure(
                    "Errore DHL API: ${e.localizedMessage ?: "connessione fallita"}"
                )
            }
        }

    internal fun parseDhlResponse(body: String): TrackingFetchResult {
        val root = json.parseToJsonElement(body).jsonObject
        val shipments = root["shipments"]?.jsonArray ?: JsonArray(emptyList())
        val shipment = shipments.firstOrNull()?.jsonObject
            ?: return TrackingFetchResult.Failure("Nessuna spedizione restituita da DHL API.")

        val etaRaw = shipment["estimatedTimeOfDelivery"]?.jsonPrimitive?.contentOrNull
            ?: shipment["estimatedDeliveryTimeFrame"]?.jsonObject
                ?.get("estimatedFrom")?.jsonPrimitive?.contentOrNull
            ?: shipment["estimatedDeliveryTimeFrame"]?.jsonObject
                ?.get("estimatedThrough")?.jsonPrimitive?.contentOrNull
        val etaMs = TrackingDateParser.parseToEpochMs(etaRaw)

        val statusObj = shipment["status"]?.jsonObject
        val topStatusCode = statusObj?.get("statusCode")?.jsonPrimitive?.contentOrNull
        val topStatusText = statusObj?.get("status")?.jsonPrimitive?.contentOrNull
        val topDescription = statusObj?.get("description")?.jsonPrimitive?.contentOrNull

        val eventsArray = shipment["events"]?.jsonArray ?: JsonArray(emptyList())
        val events = eventsArray.mapNotNull { elem ->
            val obj = elem.jsonObject
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull
                ?: obj["status"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val ts = obj["timestamp"]?.jsonPrimitive?.contentOrNull
            val evCode = obj["statusCode"]?.jsonPrimitive?.contentOrNull
            val evStatusText = obj["status"]?.jsonPrimitive?.contentOrNull
            val addressObj = obj["location"]?.jsonObject?.get("address")?.jsonObject
            val locality = addressObj?.get("addressLocality")?.jsonPrimitive?.contentOrNull
            val country = addressObj?.get("countryCode")?.jsonPrimitive?.contentOrNull
            val location = listOfNotNull(locality, country)
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .ifBlank { null }

            RawTrackingEvent(
                timestampEpochMs = TrackingDateParser.parseToEpochMs(ts) ?: System.currentTimeMillis(),
                description = desc,
                location = location,
                status = mapDhlStatus(evCode, "$evStatusText $desc")
            )
        }.sortedByDescending { it.timestampEpochMs }

        val combinedTopText = listOfNotNull(topStatusText, topDescription, events.firstOrNull()?.description)
            .joinToString(" ")
        val mappedStatus = mapDhlStatus(topStatusCode, combinedTopText)
        val detail = topDescription?.takeIf { it.isNotBlank() }
            ?: events.firstOrNull()?.description
            ?: topStatusText?.takeIf { it.isNotBlank() }
            ?: mappedStatus.labelIt

        val topAddress = statusObj?.get("location")?.jsonObject?.get("address")?.jsonObject
        val topLocation = listOfNotNull(
            topAddress?.get("addressLocality")?.jsonPrimitive?.contentOrNull,
            topAddress?.get("countryCode")?.jsonPrimitive?.contentOrNull
        ).filter { it.isNotBlank() }.joinToString(", ").ifBlank { null }

        val lastLocation = topLocation ?: events.firstOrNull { !it.location.isNullOrBlank() }?.location

        return TrackingFetchResult.Success(
            status = mappedStatus,
            statusDetail = detail,
            lastLocation = lastLocation,
            estimatedDeliveryEpochMs = etaMs,
            events = events,
            detectedCourier = Courier.DHL,
            providerName = displayName
        )
    }

    private fun mapDhlStatus(statusCode: String?, description: String?): ShipmentStatus {
        val code = statusCode.orEmpty().lowercase()
        val desc = description.orEmpty().lowercase()

        return when {
            code == "delivered" || desc.contains("delivered") || desc.contains("consegnat") ->
                ShipmentStatus.DELIVERED
            desc.contains("out for delivery") || desc.contains("with delivery courier") ||
                desc.contains("in consegna") || desc.contains("affidata al corriere") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            desc.contains("ready for collection") || desc.contains("servicepoint") ||
                desc.contains("pronto per il ritiro") || desc.contains("disponibile per il ritiro") ||
                desc.contains("locker") ->
                ShipmentStatus.READY_FOR_PICKUP
            code == "failure" || desc.contains("exception") || desc.contains("undeliverable") ||
                desc.contains("delivery attempted") || desc.contains("tentativo") ||
                desc.contains("giacenza") || desc.contains("hold") ->
                ShipmentStatus.EXCEPTION
            code == "transit" -> ShipmentStatus.IN_TRANSIT
            code == "pre-transit" || desc.contains("shipment information received") ||
                desc.contains("informazioni sulla spedizione ricevute") ->
                ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.PENDING
        }
    }
}
