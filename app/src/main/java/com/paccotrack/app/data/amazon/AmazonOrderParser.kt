package com.paccotrack.app.data.amazon

import com.paccotrack.app.domain.detection.CourierDetector
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

data class ImportedAmazonOrder(
    val orderId: String,
    val trackingNumber: String,
    val courier: Courier,
    val title: String,
    val status: ShipmentStatus,
    val statusText: String,
    val estimatedDeliveryEpochMs: Long?,
    val trackingUrl: String?,
    val isDelivered: Boolean
)

data class AmazonScanResult(
    val incomingOrders: List<ImportedAmazonOrder>,
    val deliveredOrders: List<ImportedAmazonOrder>,
    val skippedCancelledCount: Int
)

/**
 * Extracts and parses incoming orders from a logged-in Amazon.it WebView session
 * (supporting both the Orders list page and individual Progress Tracker pages).
 * Automatically filters out cancelled, refunded, returned, and digital-only orders.
 */
object AmazonOrderParser {

    const val ORDERS_URL = "https://www.amazon.it/your-orders/orders?timeFilter=months-3"
    const val OPEN_ORDERS_URL = "https://www.amazon.it/gp/your-account/order-history?orderFilter=open"

    private val json = Json { ignoreUnknownKeys = true }

    private val italianMonths = mapOf(
        "gennaio" to Month.JANUARY, "gen" to Month.JANUARY,
        "febbraio" to Month.FEBRUARY, "feb" to Month.FEBRUARY,
        "marzo" to Month.MARCH, "mar" to Month.MARCH,
        "aprile" to Month.APRIL, "apr" to Month.APRIL,
        "maggio" to Month.MAY, "mag" to Month.MAY,
        "giugno" to Month.JUNE, "giu" to Month.JUNE,
        "luglio" to Month.JULY, "lug" to Month.JULY,
        "agosto" to Month.AUGUST, "ago" to Month.AUGUST,
        "settembre" to Month.SEPTEMBER, "set" to Month.SEPTEMBER,
        "ottobre" to Month.OCTOBER, "ott" to Month.OCTOBER,
        "novembre" to Month.NOVEMBER, "nov" to Month.NOVEMBER,
        "dicembre" to Month.DECEMBER, "dic" to Month.DECEMBER
    )

    /**
     * JavaScript snippet executed inside the user's logged-in Amazon.it WebView.
     * Reads the orders currently rendered on screen (both mobile & desktop Amazon.it layouts,
     * plus single-package progress-tracker pages) and passes full card context so cancelled,
     * returned, refunded, and already-delivered orders are reliably classified.
     */
    val EXTRACTION_JS: String = """
        (function() {
          try {
            var results = [];
            var seen = {};
            var url = window.location.href || "";
            var orderIdRegex = /\b\d{3}-\d{7}-\d{7}\b/;

            function absUrl(href) {
              if (!href) return "";
              try { return new URL(href, window.location.origin).href; } catch (e) { return href; }
            }

            // Case 1: Single package progress-tracker page
            if (url.indexOf("progress-tracker") !== -1 || url.indexOf("ship-track") !== -1) {
              var bodyText = (document.body && document.body.innerText) ? document.body.innerText : "";
              var compactBody = bodyText.replace(/\s+/g, " ").trim();
              var orderMatch = url.match(/orderId=(\d{3}-\d{7}-\d{7})/i) || bodyText.match(orderIdRegex);
              var orderId = orderMatch ? (orderMatch[1] || orderMatch[0]) : "";

              var statusEl = document.querySelector(".pt-promise-main-slot, #primaryStatus, .milestone-primaryMessage, h1, h2");
              var statusText = statusEl ? statusEl.innerText.trim().replace(/\s+/g, " ") : "";

              var trackMatch = bodyText.match(/(?:ID\s*(?:spedizione|tracciamento)|Numero\s*di\s*tracciamento|Tracking\s*ID)\s*[:#]?\s*([A-Za-z0-9\-]{8,28})/i);
              var trackingCode = trackMatch ? trackMatch[1].trim() : "";

              var carrierMatch = bodyText.match(/(?:Spedito\s*con|Corriere|Consegnato\s*da)\s*[:#]?\s*([A-Za-z0-9 \/\-]{2,32})/i);
              var carrierText = carrierMatch ? carrierMatch[1].split("\n")[0].trim() : "";

              var titleEl = document.querySelector(".pt-item-title, img[alt]");
              var title = "";
              if (titleEl) {
                title = (titleEl.innerText || titleEl.getAttribute("alt") || "").trim();
              }

              if (orderId || trackingCode || statusText) {
                results.push({
                  orderId: orderId || trackingCode,
                  trackingCode: trackingCode,
                  carrierHint: carrierText,
                  title: title || ("Ordine Amazon " + (orderId || trackingCode)),
                  statusText: statusText || "In transito",
                  cardText: compactBody.substring(0, 700),
                  trackingUrl: url,
                  hasTrackLink: true
                });
              }
              return JSON.stringify(results);
            }

            // Case 2: Orders list page (mobile & desktop Amazon.it selectors)
            var cards = document.querySelectorAll(".order-card, .js-order-card, .order, .a-box-group.a-spacing-base, [data-component='orderCard']");
            if (!cards || cards.length === 0) {
              var links = document.querySelectorAll("a[href*='order-details'], a[href*='progress-tracker']");
              var parentSet = [];
              for (var i = 0; i < links.length; i++) {
                var box = links[i].closest(".a-box-group, .a-box, li, section, article") || links[i].parentElement;
                if (box && parentSet.indexOf(box) === -1) parentSet.push(box);
              }
              cards = parentSet;
            }

            for (var c = 0; c < cards.length; c++) {
              var card = cards[c];
              var text = (card.innerText || "").replace(/\s+/g, " ").trim();
              if (!text || text.length < 15) continue;

              var oid = "";
              var mText = text.match(orderIdRegex);
              if (mText) oid = mText[0];
              if (!oid) {
                var aAll = card.querySelectorAll("a[href]");
                for (var k = 0; k < aAll.length; k++) {
                  var mHref = (aAll[k].getAttribute("href") || "").match(orderIdRegex);
                  if (mHref) { oid = mHref[0]; break; }
                }
              }
              if (!oid || seen[oid]) continue;

              var trackLinkEl = card.querySelector("a[href*='progress-tracker'], a[href*='ship-track']");
              var detailsLinkEl = card.querySelector("a[href*='order-details']");
              var trackingUrl = absUrl(
                (trackLinkEl && trackLinkEl.getAttribute("href")) ||
                (detailsLinkEl && detailsLinkEl.getAttribute("href")) ||
                ""
              );

              var statusNode = card.querySelector(".delivery-box__primary-text, .yohtmlc-shipment-status-primaryText, .shipment-top-row .a-size-medium, .a-color-success, h4, h3");
              var statusText = statusNode ? statusNode.innerText.replace(/\s+/g, " ").trim() : "";
              if (!statusText) {
                var sm = text.match(/(Ordine annullato[^.\n]{0,35}|Annullat[oa][^.\n]{0,35}|Rimbors[oa][^.\n]{0,35}|Reso\s+(?:completato|ricevuto|avviato|richiesto)[^.\n]{0,35}|Restituit[oa][^.\n]{0,35}|In consegna[^.\n]{0,45}|In arrivo[^.\n]{0,45}|Consegna prevista[^.\n]{0,45}|Pronto per il ritiro[^.\n]{0,45}|Consegnat[oa][^.\n]{0,45}|Ritirat[oa][^.\n]{0,35}|Spedito[^.\n]{0,35}|In preparazione[^.\n]{0,35}|Ordinato[^.\n]{0,30})/i);
                statusText = sm ? sm[1].trim() : "";
              }

              var titleNode = card.querySelector(".yohtmlc-product-title a, .yohtmlc-item a[href*='/dp/'], .yohtmlc-item a[href*='/gp/product/'], a[href*='/dp/'], a[href*='/gp/product/']");
              var title = titleNode ? titleNode.innerText.replace(/\s+/g, " ").trim() : "";
              if (!title) {
                var img = card.querySelector("img[alt]");
                if (img && img.getAttribute("alt")) title = img.getAttribute("alt").trim();
              }
              if (!title) title = "Ordine Amazon " + oid;
              if (title.length > 80) title = title.substring(0, 77) + "...";

              seen[oid] = true;
              results.push({
                orderId: oid,
                trackingCode: "",
                carrierHint: "",
                title: title,
                statusText: statusText,
                cardText: text.substring(0, 700),
                trackingUrl: trackingUrl,
                hasTrackLink: !!trackLinkEl
              });
            }

            return JSON.stringify(results);
          } catch (err) {
            return JSON.stringify({ error: String(err) });
          }
        })();
    """.trimIndent()

    /**
     * Parses the JSON string returned by [EXTRACTION_JS], separating incoming active orders
     * from already-delivered orders and filtering out cancelled, returned, refunded, and digital orders.
     */
    fun scanExtractedJson(
        rawJsResult: String?,
        referenceDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): AmazonScanResult {
        if (rawJsResult.isNullOrBlank() || rawJsResult == "null") {
            return AmazonScanResult(emptyList(), emptyList(), 0)
        }

        // WebView.evaluateJavascript wraps returned JS strings in quotes & escapes
        val unwrapped = try {
            val trimmed = rawJsResult.trim()
            if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                json.parseToJsonElement(trimmed).jsonPrimitive.content
            } else {
                trimmed
            }
        } catch (_: Exception) {
            rawJsResult
        }

        val element = runCatching { json.parseToJsonElement(unwrapped) }.getOrNull()
            ?: return AmazonScanResult(emptyList(), emptyList(), 0)
        if (element !is JsonArray) return AmazonScanResult(emptyList(), emptyList(), 0)

        val incoming = mutableListOf<ImportedAmazonOrder>()
        val delivered = mutableListOf<ImportedAmazonOrder>()
        var skippedCancelled = 0

        for (item in element) {
            val obj = runCatching { item.jsonObject }.getOrNull() ?: continue
            val orderId = obj["orderId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawTracking = obj["trackingCode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val carrierHint = obj["carrierHint"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val statusText = obj["statusText"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cardText = obj["cardText"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val trackingUrl = obj["trackingUrl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val hasTrackLink = obj["hasTrackLink"]?.jsonPrimitive?.booleanOrNull ?: false

            if (orderId.isBlank() && rawTracking.isBlank()) continue

            // Exclude cancelled, refunded, returned, or digital-only orders
            if (isCancelledReturnedOrDigital(statusText, cardText)) {
                skippedCancelled++
                continue
            }

            val resolvedTracking = if (rawTracking.length >= 6) {
                CourierDetector.normalize(rawTracking)
            } else {
                orderId
            }

            val resolvedCourier = resolveCourier(rawTracking, carrierHint)
            val combinedForStatus = statusText.ifBlank { cardText }
            val deliveredFlag = isDeliveredOrder(statusText, cardText)
            val status = if (deliveredFlag) {
                ShipmentStatus.DELIVERED
            } else {
                parseAmazonStatus(combinedForStatus, hasTrackLink)
            }

            // If we have neither a tracking link nor an active shipment status signal (e.g. an old archive card
            // whose status text wasn't parsed), skip it so we don't import stale non-incoming orders.
            if (!deliveredFlag && !hasTrackLink && statusText.isBlank() && !hasActiveShipmentSignal(cardText)) {
                skippedCancelled++
                continue
            }

            val etaMs = if (!deliveredFlag) {
                parseItalianEta(statusText.ifBlank { cardText }, referenceDate, zoneId)
            } else {
                null
            }

            val order = ImportedAmazonOrder(
                orderId = orderId.ifBlank { resolvedTracking },
                trackingNumber = resolvedTracking,
                courier = resolvedCourier,
                title = title.ifBlank { "Ordine Amazon $orderId" },
                status = status,
                statusText = statusText.ifBlank { status.labelIt },
                estimatedDeliveryEpochMs = etaMs,
                trackingUrl = trackingUrl,
                isDelivered = deliveredFlag
            )

            if (deliveredFlag) {
                delivered += order
            } else {
                incoming += order
            }
        }

        return AmazonScanResult(
            incomingOrders = incoming,
            deliveredOrders = delivered,
            skippedCancelledCount = skippedCancelled
        )
    }

    /**
     * Convenience wrapper returning all non-cancelled orders (incoming followed by delivered).
     */
    fun parseExtractedJson(
        rawJsResult: String?,
        referenceDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ImportedAmazonOrder> {
        val scan = scanExtractedJson(rawJsResult, referenceDate, zoneId)
        return scan.incomingOrders + scan.deliveredOrders
    }

    internal fun isCancelledReturnedOrDigital(statusText: String, cardText: String): Boolean {
        val s = "$statusText $cardText".lowercase()
        val exclusionKeywords = listOf(
            "annullat",
            "cancellat",
            "order cancelled",
            "canceled",
            "rimbors",
            "reso completato",
            "reso ricevuto",
            "reso avviato",
            "reso richiesto",
            "reso in transito",
            "restituit",
            "refunded",
            "returned",
            "ordine digitale",
            "buono regalo digitale",
            "prime video",
            "kindle store"
        )
        return exclusionKeywords.any { s.contains(it) }
    }

    internal fun isDeliveredOrder(statusText: String, cardText: String): Boolean {
        val primary = statusText.lowercase()
        val full = "$statusText $cardText".lowercase()

        // Explicit non-delivered phrases that contain substrings of "consegna" / "ritiro"
        val activeOverrides = listOf(
            "in consegna",
            "in arrivo",
            "consegna prevista",
            "non consegnat",
            "tentativo di consegna",
            "pronto per il ritiro",
            "disponibile per il ritiro"
        )
        if (activeOverrides.any { primary.contains(it) }) return false

        if (primary.contains("consegnat") || primary.contains("ritirat") || primary.contains("delivered")) {
            return true
        }

        // Fallback to full card text if primary status was empty
        if (primary.isBlank() && !activeOverrides.any { full.contains(it) }) {
            return Regex("\\b(consegnat[oa]|ritirat[oa]|delivered)\\b").containsMatchIn(full)
        }
        return false
    }

    private fun hasActiveShipmentSignal(cardText: String): Boolean {
        val t = cardText.lowercase()
        return listOf(
            "in consegna",
            "in arrivo",
            "consegna prevista",
            "pronto per il ritiro",
            "traccia il mio pacco",
            "spedito",
            "in preparazione",
            "non ancora spedito",
            "ordinato"
        ).any { t.contains(it) }
    }

    internal fun resolveCourier(rawTracking: String, carrierHint: String): Courier {
        val hint = carrierHint.lowercase()
        when {
            hint.contains("poste") || hint.contains("sda") -> return Courier.POSTE_ITALIANE
            hint.contains("brt") || hint.contains("bartolini") -> return Courier.BRT
            hint.contains("gls") -> return Courier.GLS
            hint.contains("dhl") -> return Courier.DHL
            hint.contains("ups") -> return Courier.UPS
            hint.contains("fedex") -> return Courier.FEDEX
            hint.contains("inpost") -> return Courier.INPOST
            hint.contains("tnt") -> return Courier.TNT
            hint.contains("dpd") -> return Courier.DPD
            hint.contains("amazon") -> return Courier.AMAZON
        }

        if (rawTracking.length >= 8) {
            val detected = CourierDetector.suggest(rawTracking, maxSuggestions = 1).firstOrNull()
            if (detected != null) return detected.courier
        }
        return Courier.AMAZON
    }

    internal fun parseAmazonStatus(text: String, hasTrackLink: Boolean = false): ShipmentStatus {
        val t = text.lowercase()
        return when {
            t.contains("in consegna") || t.contains("in arrivo oggi") || t.contains("arriva oggi") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            t.contains("pronto per il ritiro") || t.contains("disponibile per il ritiro") ||
                (t.contains("locker") && t.contains("pronto")) ->
                ShipmentStatus.READY_FOR_PICKUP
            t.contains("ritardo") || t.contains("tentativo") || t.contains("non consegnato") ||
                t.contains("problema") ->
                ShipmentStatus.EXCEPTION
            t.contains("in arrivo") || t.contains("spedito") || t.contains("in transito") ||
                t.contains("consegna prevista") ->
                ShipmentStatus.IN_TRANSIT
            t.contains("ordinato") || t.contains("preparazione") || t.contains("non ancora spedito") ->
                ShipmentStatus.INFO_RECEIVED
            hasTrackLink -> ShipmentStatus.IN_TRANSIT
            else -> ShipmentStatus.INFO_RECEIVED
        }
    }

    /**
     * Parses Italian Amazon ETA phrases such as:
     * - "In consegna oggi entro le 22:00"
     * - "In arrivo domani"
     * - "In arrivo venerdì 20 dicembre" / "Consegna prevista 5 gen"
     */
    internal fun parseItalianEta(
        text: String,
        referenceDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val lower = text.lowercase()

        val resolvedDate: LocalDate? = when {
            lower.contains("oggi") -> referenceDate
            lower.contains("domani") && !lower.contains("dopodomani") -> referenceDate.plusDays(1)
            lower.contains("dopodomani") -> referenceDate.plusDays(2)
            else -> {
                val dateRegex = Regex("\\b(\\d{1,2})\\s+([a-zàèéìòù]{3,10})(?:\\s+(\\d{4}))?\\b")
                var found: LocalDate? = null
                for (match in dateRegex.findAll(lower)) {
                    val day = match.groupValues[1].toIntOrNull() ?: continue
                    val monthToken = match.groupValues[2]
                    val month = italianMonths[monthToken] ?: continue
                    val explicitYear = match.groupValues[3].toIntOrNull()

                    val year = explicitYear ?: run {
                        // Handle December -> January rollover cleanly
                        val candidate = runCatching { LocalDate.of(referenceDate.year, month, day) }.getOrNull()
                        if (candidate != null && candidate.isBefore(referenceDate.minusDays(14))) {
                            referenceDate.year + 1
                        } else {
                            referenceDate.year
                        }
                    }

                    found = runCatching { LocalDate.of(year, month, day) }.getOrNull()
                    if (found != null) break
                }
                found
            }
        }

        return resolvedDate?.atTime(18, 0)?.atZone(zoneId)?.toInstant()?.toEpochMilli()
    }
}
