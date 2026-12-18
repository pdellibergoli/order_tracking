package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Modular direct courier adapters for carriers offering public JSON/REST endpoints
 * (Poste Italiane / SDA, InPost, and GLS Italy). Gracefully degrades when a carrier
 * blocks direct calls or requires an aggregator API.
 */
class DirectCourierProvider(
    private val httpClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : TrackingProvider {

    override val id: String = "direct"
    override val displayName: String = "Connettori Diretti"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    override suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult =
        withContext(Dispatchers.IO) {
            if (isDhlSupplyChainUrl(request.customTrackingUrl)) {
                return@withContext fetchDhlSupplyChain(request.customTrackingUrl!!)
            }

            when (request.courier) {
                Courier.POSTE_ITALIANE -> fetchPosteItaliane(request.trackingNumber)
                Courier.INPOST -> fetchInPost(request.trackingNumber)
                Courier.GLS -> fetchGlsItaly(request.trackingNumber)
                Courier.AMAZON -> fetchAmazonShippingIt(request.trackingNumber)
                else -> TrackingFetchResult.NotSupported(
                    "Nessun connettore diretto per ${request.courier.displayName}. Configura un'API aggregatore (17TRACK / Ship24) o usa il link ufficiale."
                )
            }
        }

    private fun fetchPosteItaliane(trackingNumber: String): TrackingFetchResult {
        return try {
            val payload = buildJsonObject {
                put("tipoRichiedente", JsonPrimitive("WEB"))
                put("codiceSpedizione", JsonPrimitive(trackingNumber))
                put("periodoRicerca", JsonPrimitive(1))
            }

            val req = Request.Builder()
                .url("https://www.poste.it/online/dovequando/DQ-REST/ricercasemplice")
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json;charset=UTF-8")
                .addHeader("Origin", "https://www.poste.it")
                .addHeader("Referer", "https://www.poste.it/cerca/index.html")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return TrackingFetchResult.Failure("Poste Italiane ha risposto HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                parsePosteResponse(body)
            }
        } catch (e: Exception) {
            TrackingFetchResult.Failure("Connettore Poste Italiane non raggiungibile: ${e.localizedMessage ?: "errore di rete"}")
        }
    }

    internal fun parsePosteResponse(body: String): TrackingFetchResult {
        val root = json.parseToJsonElement(body).jsonObject
        val movimenti = root["listaMovimenti"]?.jsonArray ?: JsonArray(emptyList())
        if (movimenti.isEmpty()) {
            val esito = root["esitoRicerca"]?.jsonPrimitive?.contentOrNull
            return TrackingFetchResult.Failure(
                esito?.takeIf { it.isNotBlank() } ?: "Spedizione non ancora presente nei sistemi Poste Italiane."
            )
        }

        val events = movimenti.mapNotNull { elem ->
            val obj = elem.jsonObject
            val desc = obj["statoLavorazione"]?.jsonPrimitive?.contentOrNull
                ?: obj["box"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val location = obj["luogo"]?.jsonPrimitive?.contentOrNull
            val epochMs = obj["dataOra"]?.jsonPrimitive?.longOrNull
                ?: TrackingDateParser.parseToEpochMs(obj["data"]?.jsonPrimitive?.contentOrNull)
                ?: System.currentTimeMillis()

            RawTrackingEvent(
                timestampEpochMs = epochMs,
                description = desc,
                location = location?.takeIf { it.isNotBlank() },
                status = inferItalianStatus(desc)
            )
        }.sortedByDescending { it.timestampEpochMs }

        val latest = events.first()
        val etaMs = root["dataConsegnaPrevista"]?.jsonPrimitive?.longOrNull
            ?: TrackingDateParser.parseToEpochMs(root["dataConsegnaPrevista"]?.jsonPrimitive?.contentOrNull)

        return TrackingFetchResult.Success(
            status = latest.status,
            statusDetail = latest.description,
            lastLocation = events.firstOrNull { !it.location.isNullOrBlank() }?.location,
            estimatedDeliveryEpochMs = etaMs,
            events = events,
            detectedCourier = Courier.POSTE_ITALIANE,
            providerName = "Poste Italiane Diretto"
        )
    }

    private fun fetchInPost(trackingNumber: String): TrackingFetchResult {
        return try {
            val req = Request.Builder()
                .url("https://api-shipx-it.easypack24.net/v1/tracking/$trackingNumber")
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (response.code == 404) {
                    return TrackingFetchResult.Failure("Codice InPost non trovato.")
                }
                if (!response.isSuccessful) {
                    return TrackingFetchResult.Failure("InPost ha risposto HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                parseInPostResponse(body)
            }
        } catch (e: Exception) {
            TrackingFetchResult.Failure("Connettore InPost non raggiungibile: ${e.localizedMessage ?: "errore di rete"}")
        }
    }

    internal fun parseInPostResponse(body: String): TrackingFetchResult {
        val root = json.parseToJsonElement(body).jsonObject
        val details = root["tracking_details"]?.jsonArray ?: JsonArray(emptyList())
        if (details.isEmpty()) {
            return TrackingFetchResult.Failure("Nessun evento ancora registrato su InPost.")
        }

        val events = details.mapNotNull { elem ->
            val obj = elem.jsonObject
            val rawStatus = obj["status"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val dt = obj["datetime"]?.jsonPrimitive?.contentOrNull
            val agency = obj["agency"]?.jsonPrimitive?.contentOrNull
            val description = mapInPostDescription(rawStatus)
            RawTrackingEvent(
                timestampEpochMs = TrackingDateParser.parseToEpochMs(dt) ?: System.currentTimeMillis(),
                description = description,
                location = agency?.takeIf { it.isNotBlank() },
                status = mapInPostStatus(rawStatus)
            )
        }.sortedByDescending { it.timestampEpochMs }

        val latest = events.first()
        return TrackingFetchResult.Success(
            status = latest.status,
            statusDetail = latest.description,
            lastLocation = events.firstOrNull { !it.location.isNullOrBlank() }?.location,
            estimatedDeliveryEpochMs = null,
            events = events,
            detectedCourier = Courier.INPOST,
            providerName = "InPost Diretto"
        )
    }

    private fun fetchGlsItaly(trackingNumber: String): TrackingFetchResult {
        return try {
            val req = Request.Builder()
                .url("https://www.gls-italy.com/api/tracking?code=$trackingNumber")
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return TrackingFetchResult.Failure(
                        "Endpoint diretto GLS non disponibile (HTTP ${response.code}). Usa 17TRACK/Ship24 o apri il sito GLS."
                    )
                }
                val body = response.body?.string().orEmpty()
                if (!body.trimStart().startsWith("{")) {
                    return TrackingFetchResult.Failure(
                        "GLS richiede verifica browser. Configura 17TRACK/Ship24 oppure apri il tracking ufficiale."
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val list = root["events"]?.jsonArray ?: JsonArray(emptyList())
                if (list.isEmpty()) {
                    return TrackingFetchResult.Failure("Nessun evento trovato su GLS Italy.")
                }
                val events = list.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val desc = obj["description"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val loc = obj["location"]?.jsonPrimitive?.contentOrNull
                    val date = obj["date"]?.jsonPrimitive?.contentOrNull
                    RawTrackingEvent(
                        timestampEpochMs = TrackingDateParser.parseToEpochMs(date) ?: System.currentTimeMillis(),
                        description = desc,
                        location = loc,
                        status = inferItalianStatus(desc)
                    )
                }.sortedByDescending { it.timestampEpochMs }

                val latest = events.first()
                TrackingFetchResult.Success(
                    status = latest.status,
                    statusDetail = latest.description,
                    lastLocation = latest.location,
                    estimatedDeliveryEpochMs = null,
                    events = events,
                    detectedCourier = Courier.GLS,
                    providerName = "GLS Diretto"
                )
            }
        } catch (e: Exception) {
            TrackingFetchResult.Failure("Connettore GLS non raggiungibile: ${e.localizedMessage ?: "errore di rete"}")
        }
    }

    private fun inferItalianStatus(description: String): ShipmentStatus {
        val d = description.lowercase()
        return when {
            d.contains("consegnat") || d.contains("ritirato dal destinatario") -> ShipmentStatus.DELIVERED
            d.contains("in consegna") || d.contains("affidata al portalettere") || d.contains("corriere in uscita") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            d.contains("pronto per il ritiro") || d.contains("disponibile per il ritiro") ||
                d.contains("ufficio postale") && d.contains("ritiro") || d.contains("locker") ->
                ShipmentStatus.READY_FOR_PICKUP
            d.contains("tentativo") || d.contains("giacenza") || d.contains("destinatario assente") ||
                d.contains("indirizzo errato") || d.contains("anomalia") ->
                ShipmentStatus.EXCEPTION
            d.contains("etichetta") || d.contains("presa in carico telematica") || d.contains("preavviso") ->
                ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.IN_TRANSIT
        }
    }

    private fun mapInPostStatus(raw: String): ShipmentStatus = when (raw.lowercase()) {
        "delivered", "collected_from_compartment" -> ShipmentStatus.DELIVERED
        "ready_to_pickup", "ready_to_pickup_from_pok", "ready_to_pickup_from_branch" -> ShipmentStatus.READY_FOR_PICKUP
        "out_for_delivery" -> ShipmentStatus.OUT_FOR_DELIVERY
        "avizo", "undelivered", "rejected_by_receiver", "returned_to_sender" -> ShipmentStatus.EXCEPTION
        "created", "confirmed", "offers_prepared" -> ShipmentStatus.INFO_RECEIVED
        else -> ShipmentStatus.IN_TRANSIT
    }

    private fun mapInPostDescription(raw: String): String = when (raw.lowercase()) {
        "created", "confirmed" -> "Spedizione creata dal mittente"
        "dispatched_by_sender" -> "Pacco affidato a InPost"
        "collected_from_sender" -> "Ritirato dal corriere InPost"
        "taken_by_courier" -> "Preso in carico dal corriere"
        "adopted_at_source_branch" -> "Arrivato alla filiale di partenza"
        "sent_from_source_branch" -> "Partito dalla filiale di origine"
        "adopted_at_sorting_center" -> "In smistamento al centro InPost"
        "out_for_delivery" -> "In consegna verso il Locker / Punto Ritiro"
        "ready_to_pickup" -> "Pronto per il ritiro nel Locker InPost"
        "delivered" -> "Pacco ritirato / consegnato"
        else -> raw.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun fetchAmazonShippingIt(trackingNumber: String): TrackingFetchResult {
        // Retail Amazon Order IDs (e.g. 405-1234567-8901234) are synced via Amazon.it WebView login
        if (Regex("^\\d{3}-?\\d{7}-?\\d{7}$").matches(trackingNumber)) {
            return TrackingFetchResult.Failure(
                "Ordine Amazon.it protetto da account: usa 'Aggiorna da Amazon.it' per leggere lo stato aggiornato."
            )
        }

        return try {
            val req = Request.Builder()
                .url("https://track.amazon.it/api/tracker/$trackingNumber")
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .addHeader("Referer", "https://track.amazon.it/tracking/$trackingNumber")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return TrackingFetchResult.Failure(
                        "Amazon Shipping ha risposto HTTP ${response.code}. Usa 'Importa da Amazon.it' se è un ordine protetto da login."
                    )
                }
                val body = response.body?.string().orEmpty()
                parseAmazonShippingResponse(body)
            }
        } catch (e: Exception) {
            TrackingFetchResult.Failure(
                "Connettore Amazon Shipping non raggiungibile: ${e.localizedMessage ?: "errore di rete"}"
            )
        }
    }

    internal fun parseAmazonShippingResponse(body: String): TrackingFetchResult {
        val root = json.parseToJsonElement(body).jsonObject

        // progressTracker and eventHistory are JSON-encoded strings inside the outer JSON object
        val progressRaw = root["progressTracker"]?.jsonPrimitive?.contentOrNull
        val progressObj = progressRaw?.takeIf { it.trimStart().startsWith("{") }?.let {
            runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
        }

        val errors = progressObj?.get("errors")?.jsonArray
        if (errors != null && errors.isNotEmpty()) {
            val errCode = errors.firstOrNull()?.jsonObject?.get("errorCode")?.jsonPrimitive?.contentOrNull
            if (errCode == "TRACKING_ID_NOT_FOUND") {
                return TrackingFetchResult.Failure(
                    "Codice non trovato su track.amazon.it (se è un ordine retail Amazon.it protetto da account, usa 'Importa da Amazon.it')."
                )
            }
        }

        val summaryStatus = progressObj
            ?.get("summary")?.jsonObject
            ?.get("status")?.jsonPrimitive?.contentOrNull
        val etaRaw = progressObj?.get("expectedDeliveryDate")?.jsonPrimitive?.contentOrNull
        val etaMs = TrackingDateParser.parseToEpochMs(etaRaw)

        val eventHistoryRaw = root["eventHistory"]?.jsonPrimitive?.contentOrNull
        val historyObj = eventHistoryRaw?.takeIf { it.trimStart().startsWith("{") }?.let {
            runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
        }
        val historyArray = historyObj?.get("eventHistory")?.jsonArray ?: JsonArray(emptyList())

        val events = historyArray.mapNotNull { elem ->
            val obj = elem.jsonObject
            val eventCode = obj["eventCode"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val statusSummary = obj["statusSummary"]?.jsonObject
            val locDesc = statusSummary?.get("localisedStringId")?.jsonPrimitive?.contentOrNull
            val rawDesc = obj["description"]?.jsonPrimitive?.contentOrNull
                ?: mapAmazonEventDescription(eventCode, locDesc)
            val timeStr = obj["eventTime"]?.jsonPrimitive?.contentOrNull
            val locObj = obj["location"]?.jsonObject
            val city = locObj?.get("city")?.jsonPrimitive?.contentOrNull
            val state = locObj?.get("state")?.jsonPrimitive?.contentOrNull
            val country = locObj?.get("countryCode")?.jsonPrimitive?.contentOrNull
            val location = listOfNotNull(city, state, country)
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .ifBlank { null }

            RawTrackingEvent(
                timestampEpochMs = TrackingDateParser.parseToEpochMs(timeStr) ?: System.currentTimeMillis(),
                description = rawDesc,
                location = location,
                status = mapAmazonStatus(eventCode, rawDesc)
            )
        }.sortedByDescending { it.timestampEpochMs }

        if (events.isEmpty() && summaryStatus.isNullOrBlank()) {
            return TrackingFetchResult.Failure(
                "Nessun dato pubblico disponibile su track.amazon.it. Usa 'Importa da Amazon.it' per leggere lo stato dal tuo account."
            )
        }

        val mappedStatus = mapAmazonStatus(summaryStatus, events.firstOrNull()?.description)
        val detail = events.firstOrNull()?.description ?: mappedStatus.labelIt
        val lastLocation = events.firstOrNull { !it.location.isNullOrBlank() }?.location

        return TrackingFetchResult.Success(
            status = mappedStatus,
            statusDetail = detail,
            lastLocation = lastLocation,
            estimatedDeliveryEpochMs = etaMs,
            events = events,
            detectedCourier = Courier.AMAZON,
            providerName = "Amazon Shipping IT"
        )
    }

    private fun mapAmazonStatus(code: String?, description: String?): ShipmentStatus {
        val c = code.orEmpty().lowercase()
        val d = description.orEmpty().lowercase()
        return when {
            c.contains("delivered") || d.contains("consegnat") -> ShipmentStatus.DELIVERED
            c.contains("out_for_delivery") || c.contains("outfordelivery") || d.contains("in consegna") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            c.contains("ready_for_pickup") || c.contains("pickup") || d.contains("ritiro") || d.contains("locker") ->
                ShipmentStatus.READY_FOR_PICKUP
            c.contains("delay") || c.contains("exception") || c.contains("undeliverable") ||
                c.contains("delivery_attempted") || d.contains("ritardo") || d.contains("tentativo") ->
                ShipmentStatus.EXCEPTION
            c.contains("in_transit") || c.contains("intransit") || c.contains("departed") ||
                c.contains("arrived") || c.contains("picked_up") || c.contains("pickup_done") ->
                ShipmentStatus.IN_TRANSIT
            c.contains("ready_for_receive") || c.contains("manifest") || c.contains("created") ||
                c.contains("ordered") -> ShipmentStatus.INFO_RECEIVED
            else -> inferItalianStatus(d)
        }
    }

    private fun mapAmazonEventDescription(eventCode: String, localizedId: String?): String {
        val key = (eventCode.ifBlank { localizedId.orEmpty() }).lowercase()
        return when {
            key.contains("delivered") -> "Pacco consegnato da Amazon"
            key.contains("out_for_delivery") || key.contains("outfordelivery") -> "In consegna oggi con corriere Amazon"
            key.contains("arrived") -> "Arrivato al centro di distribuzione Amazon"
            key.contains("departed") -> "Partito dal centro di smistamento Amazon"
            key.contains("pickup_done") || key.contains("picked_up") -> "Pacco ritirato dal corriere Amazon"
            key.contains("ready_for_receive") || key.contains("manifest") -> "Spedizione creata — in preparazione"
            key.contains("delivery_attempted") -> "Tentativo di consegna effettuato"
            key.contains("delay") -> "Spedizione in ritardo"
            else -> eventCode.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                .ifBlank { "Aggiornamento spedizione Amazon" }
        }
    }

    private fun fetchDhlSupplyChain(publicUrl: String): TrackingFetchResult {
        val params = parseQueryParams(publicUrl)
        val orderId = params["id"] ?: params["order_id"]
            ?: return TrackingFetchResult.Failure("Link DHL Supply Chain non valido (parametro 'id' mancante).")
        val indexType = params["indexType"] ?: params["index_type"] ?: "CURRENT"
        val country = params["country"] ?: "IT"
        val zipCode = params["zipCode"] ?: ""

        return try {
            val encodedId = java.net.URLEncoder.encode(orderId, "UTF-8")
            val encodedIndex = java.net.URLEncoder.encode(indexType, "UTF-8")
            val encodedCountry = java.net.URLEncoder.encode(country, "UTF-8")
            val encodedZip = java.net.URLEncoder.encode(zipCode, "UTF-8")

            val apiUrl = "https://mysctrackandtrace.dhl.com/cv/orders/public" +
                "?order_id=$encodedId&index_type=$encodedIndex&country=$encodedCountry&zipCode=$encodedZip"

            val req = Request.Builder()
                .url(apiUrl)
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .addHeader("Referer", publicUrl)
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return TrackingFetchResult.Failure("DHL Supply Chain ha risposto HTTP ${response.code}.")
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return TrackingFetchResult.Failure("Risposta vuota da DHL Supply Chain. Riprova tra poco.")
                }
                parseDhlSupplyChainResponse(body)
            }
        } catch (e: Exception) {
            TrackingFetchResult.Failure(
                "Errore DHL Supply Chain: ${e.localizedMessage ?: "connessione fallita"}"
            )
        }
    }

    internal fun parseDhlSupplyChainResponse(body: String): TrackingFetchResult {
        val root = json.parseToJsonElement(body).jsonObject
        val selectedOrder = root["selectedOrder"]?.jsonObject
            ?: return TrackingFetchResult.Failure("Ordine non trovato su DHL Supply Chain.")

        val units = selectedOrder["transpUnits"]?.jsonArray ?: JsonArray(emptyList())
        val firstUnit = units.firstOrNull()?.jsonObject

        val etaRaw = firstUnit?.get("estimatedDeliveryDateTime")?.jsonPrimitive?.contentOrNull
            ?: selectedOrder["transpEstimatedTimeOfArrival"]?.jsonPrimitive?.contentOrNull
        val etaMs = TrackingDateParser.parseToEpochMs(etaRaw)

        val statuses = firstUnit?.get("statuses")?.jsonArray ?: JsonArray(emptyList())
        val events = mutableListOf<RawTrackingEvent>()

        for (elem in statuses) {
            val stObj = elem.jsonObject
            // Only completed/recorded steps have a status_datetime; planned future milestones have null
            val dtRaw = stObj["status_datetime"]?.jsonPrimitive?.contentOrNull ?: continue
            val tsMs = TrackingDateParser.parseToEpochMs(dtRaw) ?: continue

            val statusName = stObj["status_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val eventName = stObj["event_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val altDesc = stObj["event_alt_description"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }

            val description = altDesc ?: mapDhlSupplyChainDescription(statusName.ifBlank { eventName })

            val addrObj = stObj["event_address"]?.jsonObject
            val location = listOfNotNull(
                addrObj?.get("city")?.jsonPrimitive?.contentOrNull,
                addrObj?.get("region")?.jsonPrimitive?.contentOrNull,
                addrObj?.get("country")?.jsonPrimitive?.contentOrNull
            ).filter { it.isNotBlank() }.joinToString(", ").ifBlank { null }

            events += RawTrackingEvent(
                timestampEpochMs = tsMs,
                description = description,
                location = location,
                status = mapDhlSupplyChainStatus(statusName.ifBlank { eventName }, description)
            )
        }

        val sortedEvents = events.sortedByDescending { it.timestampEpochMs }
        val unitStatus = firstUnit?.get("status")?.jsonPrimitive?.contentOrNull
        val latestEvent = sortedEvents.firstOrNull()

        val mappedStatus = latestEvent?.status
            ?: mapDhlSupplyChainStatus(unitStatus.orEmpty(), "")
        val detail = latestEvent?.description
            ?: mapDhlSupplyChainDescription(unitStatus.orEmpty())
        val lastLocation = sortedEvents.firstOrNull { !it.location.isNullOrBlank() }?.location

        return TrackingFetchResult.Success(
            status = mappedStatus,
            statusDetail = detail,
            lastLocation = lastLocation,
            estimatedDeliveryEpochMs = etaMs,
            events = sortedEvents,
            detectedCourier = Courier.DHL,
            providerName = "DHL Supply Chain"
        )
    }

    private fun mapDhlSupplyChainStatus(statusName: String, desc: String): ShipmentStatus {
        val s = statusName.lowercase()
        val d = desc.lowercase()
        return when {
            s.contains("deliver") || d.contains("consegnat") -> ShipmentStatus.DELIVERED
            s.contains("out for delivery") || d.contains("in consegna") -> ShipmentStatus.OUT_FOR_DELIVERY
            s.contains("pickup") || d.contains("pronto per il ritiro") -> ShipmentStatus.READY_FOR_PICKUP
            s.contains("exception") || s.contains("cancel") || s.contains("delay") ||
                d.contains("giacenza") || d.contains("anomalia") || d.contains("ritardo") -> ShipmentStatus.EXCEPTION
            s.contains("transit") || s.contains("dispatch") || s.contains("shipped") ||
                d.contains("in transito") || d.contains("partit") || d.contains("spedito") -> ShipmentStatus.IN_TRANSIT
            s.contains("created") || s.contains("processing") || s.contains("planned") ||
                d.contains("ricevut") || d.contains("evadibile") || d.contains("preparazione") -> ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.IN_TRANSIT
        }
    }

    private fun mapDhlSupplyChainDescription(statusName: String): String = when (statusName.lowercase()) {
        "created" -> "Ordine ricevuto"
        "processing" -> "In preparazione"
        "planned" -> "Spedizione pianificata"
        "dispatched" -> "Spedito dal magazzino DHL"
        "in transit" -> "In transito"
        "out for delivery" -> "In consegna"
        "delivered" -> "Consegnato"
        else -> statusName.ifBlank { "Aggiornamento DHL Supply Chain" }
    }

    companion object {
        fun isDhlSupplyChainUrl(url: String?): Boolean =
            !url.isNullOrBlank() && url.contains("mysctrackandtrace.dhl.com", ignoreCase = true)

        fun extractTrackingNumberFromDhlSupplyChainUrl(url: String): String? {
            if (!isDhlSupplyChainUrl(url)) return null
            val params = parseQueryParams(url)
            val id = params["id"] ?: params["order_id"] ?: return null
            // e.g. "AIDA/DO75_SAMSUNG-SEI_7378796404" -> "7378796404"
            val lastSegment = id.substringAfterLast('_').substringAfterLast('/')
            return lastSegment.takeIf { it.length >= 5 } ?: id
        }

        private fun parseQueryParams(url: String): Map<String, String> {
            val query = url.substringAfter('?', "")
            if (query.isBlank()) return emptyMap()
            return query.split('&')
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) return@mapNotNull null
                    val key = pair.substring(0, idx)
                    val value = runCatching {
                        java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    }.getOrDefault(pair.substring(idx + 1))
                    key to value
                }
                .toMap()
        }
    }
}
