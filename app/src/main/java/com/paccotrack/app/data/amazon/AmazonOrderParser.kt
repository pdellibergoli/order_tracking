package com.paccotrack.app.data.amazon

import com.paccotrack.app.domain.detection.CourierDetector
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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

/**
 * Extracts and parses incoming orders from a logged-in Amazon.it WebView session
 * (supporting both the Orders list page and individual Progress Tracker pages).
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
     * Supports both desktop & mobile Amazon.it order list cards AND single-package
     * progress-tracker pages (extracting real third-party tracking numbers when visible).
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
              var orderMatch = url.match(/orderId=(\d{3}-\d{7}-\d{7})/i) || bodyText.match(orderIdRegex);
              var orderId = orderMatch ? orderMatch[1] || orderMatch[0] : "";

              var statusEl = document.querySelector(".pt-promise-main-slot, #primaryStatus, .milestone-primaryMessage, h1, h2");
              var statusText = statusEl ? statusEl.innerText.trim().replace(/\s+/g, " ") : "";

              // Look for explicit tracking ID (e.g. "ID spedizione: IT1234567890" / "Numero di tracciamento: ...")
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
                  trackingUrl: url
                });
              }
              return JSON.stringify(results);
            }

            // Case 2: Orders list page (mobile & desktop Amazon.it selectors)
            var cards = document.querySelectorAll(".order-card, .js-order-card, .order, .a-box-group.a-spacing-base, [data-component='orderCard']");
            if (!cards || cards.length === 0) {
              // Fallback for Amazon mobile layout: locate links to order-details or progress-tracker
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

              // Find order ID from text or links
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

              // Extract tracking link or order details link
              var trackLinkEl = card.querySelector("a[href*='progress-tracker'], a[href*='ship-track']");
              var detailsLinkEl = card.querySelector("a[href*='order-details']");
              var trackingUrl = absUrl(
                (trackLinkEl && trackLinkEl.getAttribute("href")) ||
                (detailsLinkEl && detailsLinkEl.getAttribute("href")) ||
                ""
              );

              // Extract primary delivery status phrase
              var statusNode = card.querySelector(".delivery-box__primary-text, .yohtmlc-shipment-status-primaryText, .shipment-top-row .a-size-medium, .a-color-success, h4, h3");
              var statusText = statusNode ? statusNode.innerText.replace(/\s+/g, " ").trim() : "";
              if (!statusText) {
                var sm = text.match(/(In consegna[^.\n]{0,45}|In arrivo[^.\n]{0,45}|Consegna prevista[^.\n]{0,45}|Pronto per il ritiro[^.\n]{0,45}|Consegnato[^.\n]{0,45}|Spedito[^.\n]{0,35}|In preparazione[^.\n]{0,35}|Ordinato[^.\n]{0,30})/i);
                statusText = sm ? sm[1].trim() : "Ordine Amazon.it";
              }

              // Extract first product title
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
                trackingUrl: trackingUrl
              });
            }

            return JSON.stringify(results);
          } catch (err) {
            return JSON.stringify({ error: String(err) });
          }
        })();
    """.trimIndent()

    /**
     * Parses the JSON string returned by [EXTRACTION_JS] (handling Android WebView's
     * JSON-quoted string wrapper from evaluateJavascript).
     */
    fun parseExtractedJson(
        rawJsResult: String?,
        referenceDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ImportedAmazonOrder> {
        if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return emptyList()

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

        val element = runCatching { json.parseToJsonElement(unwrapped) }.getOrNull() ?: return emptyList()
        if (element !is JsonArray) return emptyList()

        return element.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val orderId = obj["orderId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawTracking = obj["trackingCode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val carrierHint = obj["carrierHint"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val statusText = obj["statusText"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val trackingUrl = obj["trackingUrl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

            if (orderId.isBlank() && rawTracking.isBlank()) return@mapNotNull null

            val resolvedTracking = if (rawTracking.length >= 6) {
                CourierDetector.normalize(rawTracking)
            } else {
                orderId
            }

            val resolvedCourier = resolveCourier(rawTracking, carrierHint)
            val status = parseAmazonStatus(statusText)
            val etaMs = if (status != ShipmentStatus.DELIVERED) {
                parseItalianEta(statusText, referenceDate, zoneId)
            } else {
                null
            }

            ImportedAmazonOrder(
                orderId = orderId.ifBlank { resolvedTracking },
                trackingNumber = resolvedTracking,
                courier = resolvedCourier,
                title = title.ifBlank { "Ordine Amazon $orderId" },
                status = status,
                statusText = statusText.ifBlank { status.labelIt },
                estimatedDeliveryEpochMs = etaMs,
                trackingUrl = trackingUrl,
                isDelivered = status == ShipmentStatus.DELIVERED
            )
        }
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

    internal fun parseAmazonStatus(text: String): ShipmentStatus {
        val t = text.lowercase()
        return when {
            t.contains("consegnato") || t.contains("ritirato") -> ShipmentStatus.DELIVERED
            t.contains("in consegna") || t.contains("in arrivo oggi") || t.contains("arriva oggi") ->
                ShipmentStatus.OUT_FOR_DELIVERY
            t.contains("pronto per il ritiro") || t.contains("disponibile per il ritiro") ||
                (t.contains("locker") && t.contains("pronto")) ->
                ShipmentStatus.READY_FOR_PICKUP
            t.contains("ritardo") || t.contains("tentativo") || t.contains("non consegnato") ||
                t.contains("problema") || t.contains("annullato") ->
                ShipmentStatus.EXCEPTION
            t.contains("in arrivo") || t.contains("spedito") || t.contains("in transito") ||
                t.contains("consegna prevista") ->
                ShipmentStatus.IN_TRANSIT
            t.contains("ordinato") || t.contains("preparazione") || t.contains("non ancora spedito") ->
                ShipmentStatus.INFO_RECEIVED
            else -> ShipmentStatus.IN_TRANSIT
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
