package com.paccotrack.app.data.amazon

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class AmazonOrderParserTest {

    private val refDate = LocalDate.of(2026, 12, 18)
    private val utc = ZoneOffset.UTC

    @Test
    fun parsesWebViewQuotedOrdersJsonWithItalianEtasAndStatuses() {
        // Simulates Android WebView.evaluateJavascript escaped JSON string output
        val innerJson = """
            [
              {
                "orderId": "405-1234567-8901234",
                "trackingCode": "",
                "carrierHint": "",
                "title": "Cuffie Sony WH-1000XM5",
                "statusText": "In consegna oggi entro le 22:00",
                "trackingUrl": "https://www.amazon.it/progress-tracker/package/ref=ppx?orderId=405-1234567-8901234"
              },
              {
                "orderId": "405-2222222-3333333",
                "trackingCode": "",
                "carrierHint": "",
                "title": "Caffè in grani Lavazza",
                "statusText": "In arrivo domani",
                "trackingUrl": "https://www.amazon.it/progress-tracker/package/ref=ppx?orderId=405-2222222-3333333"
              },
              {
                "orderId": "405-4444444-5555555",
                "trackingCode": "",
                "carrierHint": "",
                "title": "Libro Kotlin",
                "statusText": "In arrivo lunedì 4 gennaio",
                "trackingUrl": "https://www.amazon.it/gp/your-account/order-details?orderID=405-4444444-5555555"
              },
              {
                "orderId": "405-6666666-7777777",
                "trackingCode": "",
                "carrierHint": "",
                "title": "Cavo USB-C",
                "statusText": "Consegnato 15 dicembre",
                "trackingUrl": ""
              }
            ]
        """.trimIndent()
        val quoted = "\"" + innerJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

        val orders = AmazonOrderParser.parseExtractedJson(quoted, referenceDate = refDate, zoneId = utc)
        assertEquals(4, orders.size)

        // 1. Out for delivery today
        val first = orders[0]
        assertEquals("405-1234567-8901234", first.orderId)
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, first.status)
        assertEquals(Courier.AMAZON, first.courier)
        assertFalse(first.isDelivered)
        assertEquals(refDate, Instant.ofEpochMilli(first.estimatedDeliveryEpochMs!!).atZone(utc).toLocalDate())

        // 2. Arriving tomorrow
        val second = orders[1]
        assertEquals(ShipmentStatus.IN_TRANSIT, second.status)
        assertEquals(LocalDate.of(2026, 12, 19), Instant.ofEpochMilli(second.estimatedDeliveryEpochMs!!).atZone(utc).toLocalDate())

        // 3. Year rollover: Dec 18, 2026 -> Jan 4, 2027
        val third = orders[2]
        assertEquals(ShipmentStatus.IN_TRANSIT, third.status)
        assertEquals(LocalDate.of(2027, 1, 4), Instant.ofEpochMilli(third.estimatedDeliveryEpochMs!!).atZone(utc).toLocalDate())

        // 4. Delivered
        val fourth = orders[3]
        assertEquals(ShipmentStatus.DELIVERED, fourth.status)
        assertTrue(fourth.isDelivered)
        assertNull(fourth.estimatedDeliveryEpochMs)
    }

    @Test
    fun resolvesThirdPartyCarrierWhenProgressTrackerExposesTrackingCode() {
        val raw = """
            [
              {
                "orderId": "405-9876543-1234567",
                "trackingCode": "3UW8492018492",
                "carrierHint": "Poste Italiane",
                "title": "Zaino da viaggio",
                "statusText": "In arrivo 22 dicembre",
                "trackingUrl": "https://www.amazon.it/progress-tracker/package?orderId=405-9876543-1234567"
              }
            ]
        """.trimIndent()

        val orders = AmazonOrderParser.parseExtractedJson(raw, referenceDate = refDate, zoneId = utc)
        assertEquals(1, orders.size)
        assertEquals(Courier.POSTE_ITALIANE, orders.first().courier)
        assertEquals("3UW8492018492", orders.first().trackingNumber)
        assertNotNull(orders.first().estimatedDeliveryEpochMs)
        assertEquals(
            LocalDate.of(2026, 12, 22),
            Instant.ofEpochMilli(orders.first().estimatedDeliveryEpochMs!!).atZone(utc).toLocalDate()
        )
    }

    @Test
    fun excludesCancelledRefundedReturnedAndDigitalOrdersAndSeparatesDelivered() {
        val raw = """
            [
              {
                "orderId": "405-1000000-0000001",
                "title": "Mouse Logitech",
                "statusText": "In arrivo domani",
                "cardText": "Ordine effettuato 17 dicembre In arrivo domani Traccia il mio pacco",
                "trackingUrl": "https://www.amazon.it/progress-tracker/package?orderId=405-1000000-0000001",
                "hasTrackLink": true
              },
              {
                "orderId": "405-1000000-0000002",
                "title": "Cover telefono",
                "statusText": "",
                "cardText": "Ordine effettuato 10 novembre Ordine annullato Totale EUR 12,99",
                "trackingUrl": "",
                "hasTrackLink": false
              },
              {
                "orderId": "405-1000000-0000003",
                "title": "Caricabatterie",
                "statusText": "Rimborso completato",
                "cardText": "Reso ricevuto e rimborso emesso",
                "trackingUrl": "",
                "hasTrackLink": false
              },
              {
                "orderId": "405-1000000-0000004",
                "title": "eBook Kindle",
                "statusText": "Ordine digitale",
                "cardText": "Ordine digitale Kindle Store",
                "trackingUrl": "",
                "hasTrackLink": false
              },
              {
                "orderId": "405-1000000-0000005",
                "title": "Lampada LED",
                "statusText": "Consegnato 12 dicembre",
                "cardText": "Consegnato 12 dicembre Il pacco è stato lasciato vicino alla porta",
                "trackingUrl": "",
                "hasTrackLink": false
              }
            ]
        """.trimIndent()

        val scan = AmazonOrderParser.scanExtractedJson(raw, referenceDate = refDate, zoneId = utc)
        assertEquals(1, scan.incomingOrders.size)
        assertEquals("405-1000000-0000001", scan.incomingOrders.first().orderId)
        assertEquals(1, scan.deliveredOrders.size)
        assertEquals("405-1000000-0000005", scan.deliveredOrders.first().orderId)
        assertEquals(3, scan.skippedCancelledCount)
    }
}
