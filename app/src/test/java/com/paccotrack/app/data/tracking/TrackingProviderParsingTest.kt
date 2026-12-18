package com.paccotrack.app.data.tracking

import com.paccotrack.app.data.repository.ParcelRepository
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingProviderParsingTest {

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesSeventeenTrackPayload() {
        val provider = SeventeenTrackProvider(client, apiKeyProvider = { "test" })
        val payload = """
            {
              "carrier": 100025,
              "track_info": {
                "latest_status": { "status": "OutForDelivery" },
                "time_metrics": {
                  "estimated_delivery_date": { "from": "2026-12-19T18:00:00Z" }
                },
                "tracking": {
                  "providers": [
                    {
                      "events": [
                        {
                          "time_iso": "2026-12-18T08:30:00Z",
                          "description": "In consegna oggi con autista BRT",
                          "location": "Milano",
                          "stage": "OutForDelivery"
                        }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = provider.parseTrackInfo(json.parseToJsonElement(payload).jsonObject, Courier.OTHER)
        assertEquals(Courier.BRT, parsed.detectedCourier)
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, parsed.status)
        assertEquals("Milano", parsed.lastLocation)
        assertNotNull(parsed.estimatedDeliveryEpochMs)
        assertEquals(1, parsed.events.size)
    }

    @Test
    fun parsesShip24Payload() {
        val provider = Ship24Provider(client, apiKeyProvider = { "test" })
        val payload = """
            {
              "data": {
                "trackings": [
                  {
                    "shipment": {
                      "statusMilestone": "in_transit",
                      "delivery": { "estimatedDeliveryDate": "2026-12-20T15:00:00Z" }
                    },
                    "events": [
                      {
                        "status": "Arrived at sorting hub",
                        "occurrenceDatetime": "2026-12-18T07:00:00Z",
                        "location": "Bologna, IT",
                        "statusMilestone": "in_transit"
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = provider.parseShip24Response(payload) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.IN_TRANSIT, parsed.status)
        assertEquals("Bologna, IT", parsed.lastLocation)
        assertNotNull(parsed.estimatedDeliveryEpochMs)
    }

    @Test
    fun parsesDirectPosteAndInPostPayloads() {
        val direct = DirectCourierProvider(client)

        val posteJson = """
            {
              "listaMovimenti": [
                {
                  "statoLavorazione": "In consegna",
                  "luogo": "ROMA CENTRO",
                  "dataOra": 1766048400000
                }
              ]
            }
        """.trimIndent()
        val posteResult = direct.parsePosteResponse(posteJson) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, posteResult.status)
        assertEquals("ROMA CENTRO", posteResult.lastLocation)

        val inpostJson = """
            {
              "tracking_details": [
                {
                  "status": "ready_to_pickup",
                  "datetime": "2026-12-18T09:15:00Z",
                  "agency": "Milano Locker 042"
                }
              ]
            }
        """.trimIndent()
        val inpostResult = direct.parseInPostResponse(inpostJson) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.READY_FOR_PICKUP, inpostResult.status)
        assertEquals("Milano Locker 042", inpostResult.lastLocation)
    }

    @Test
    fun parsesAmazonShippingItPublicPayloadAndNotFoundError() {
        val direct = DirectCourierProvider(client)

        val validJson = """
            {
              "progressTracker": "{\"errors\":[],\"summary\":{\"status\":\"OUT_FOR_DELIVERY\"},\"expectedDeliveryDate\":\"2026-12-18T20:00:00Z\"}",
              "eventHistory": "{\"eventHistory\":[{\"eventCode\":\"OUT_FOR_DELIVERY\",\"eventTime\":\"2026-12-18T08:15:00Z\",\"location\":{\"city\":\"Milano\",\"countryCode\":\"IT\"}}]}"
            }
        """.trimIndent()
        val ok = direct.parseAmazonShippingResponse(validJson) as TrackingFetchResult.Success
        assertEquals(Courier.AMAZON, ok.detectedCourier)
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, ok.status)
        assertEquals("Milano, IT", ok.lastLocation)
        assertNotNull(ok.estimatedDeliveryEpochMs)

        val notFoundJson = """
            {
              "progressTracker": "{\"errors\":[{\"errorCode\":\"TRACKING_ID_NOT_FOUND\",\"errorMessage\":\"INVALID TRACKING_ID\"}]}",
              "eventHistory": null
            }
        """.trimIndent()
        val err = direct.parseAmazonShippingResponse(notFoundJson)
        assertTrue(err is TrackingFetchResult.Failure)
    }

    @Test
    fun eventHashesAndStateFingerprintsStayStableAcrossEquivalentRefreshes() {
        val minuteStart = (1_766_050_020_000L / 60_000L) * 60_000L
        val e1 = RawTrackingEvent(minuteStart + 10_000L, "In transito  Milano", "Milano", ShipmentStatus.IN_TRANSIT)
        val e2 = RawTrackingEvent(minuteStart + 45_000L, "in transito  milano", "milano ", ShipmentStatus.IN_TRANSIT)
        assertEquals(e1.computeHash(), e2.computeHash())
        assertEquals(e1.semanticKey(), e2.semanticKey())

        val fp1 = ParcelRepository.computeStateFingerprint(ShipmentStatus.IN_TRANSIT, "In transito  Milano", "Milano")
        val fp2 = ParcelRepository.computeStateFingerprint(ShipmentStatus.IN_TRANSIT, "in transito milano", "milano")
        val fp3 = ParcelRepository.computeStateFingerprint(ShipmentStatus.OUT_FOR_DELIVERY, "In consegna", "Milano")
        assertEquals(fp1, fp2)
        assertNotEquals(fp1, fp3)
    }

    @Test
    fun parsesDhlOfficialUnifiedApiPayload() {
        val provider = DhlOfficialProvider(client, apiKeyProvider = { "test-dhl-key" })
        val payload = """
            {
              "shipments": [
                {
                  "id": "7378796404",
                  "service": "express",
                  "estimatedTimeOfDelivery": "2026-12-19T18:00:00Z",
                  "status": {
                    "timestamp": "2026-12-18T09:10:00Z",
                    "location": {
                      "address": {
                        "addressLocality": "MILANO",
                        "countryCode": "IT"
                      }
                    },
                    "statusCode": "transit",
                    "status": "With delivery courier",
                    "description": "In consegna con corriere DHL Express"
                  },
                  "events": [
                    {
                      "timestamp": "2026-12-18T09:10:00Z",
                      "location": {
                        "address": {
                          "addressLocality": "MILANO",
                          "countryCode": "IT"
                        }
                      },
                      "statusCode": "transit",
                      "status": "With delivery courier",
                      "description": "In consegna con corriere DHL Express"
                    },
                    {
                      "timestamp": "2026-12-17T22:00:00Z",
                      "location": {
                        "address": {
                          "addressLocality": "LEIPZIG",
                          "countryCode": "DE"
                        }
                      },
                      "statusCode": "transit",
                      "description": "Arrivato alla struttura di smistamento DHL"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = provider.parseDhlResponse(payload) as TrackingFetchResult.Success
        assertEquals(Courier.DHL, result.detectedCourier)
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, result.status)
        assertEquals("MILANO, IT", result.lastLocation)
        assertNotNull(result.estimatedDeliveryEpochMs)
        assertEquals(2, result.events.size)
        assertEquals("In consegna con corriere DHL Express", result.statusDetail)
    }

    @Test
    fun parsesDhlSupplyChainMyScUrlAndPayload() {
        val url = "https://mysctrackandtrace.dhl.com/order/public/detail?id=AIDA/DO75_SAMSUNG-SEI_7378796404&indexType=CURRENT&country=IT"
        assertTrue(DirectCourierProvider.isDhlSupplyChainUrl(url))
        assertEquals("7378796404", DirectCourierProvider.extractTrackingNumberFromDhlSupplyChainUrl(url))

        val direct = DirectCourierProvider(client)
        val payload = """
            {
              "selectedOrder": {
                "orderId": "AIDA/DO75_SAMSUNG-SEI_7378796404",
                "transpEstimatedTimeOfArrival": "2026-12-17T00:00:00.000Z",
                "transpUnits": [
                  {
                    "status": "Processing",
                    "estimatedDeliveryDateTime": "2026-12-17T00:00:00.000Z",
                    "statuses": [
                      {
                        "status_name": "Created",
                        "status_datetime": "2026-12-16T08:56:00.000Z",
                        "event_name": "Created",
                        "event_alt_description": "Ordine ricevuto",
                        "event_address": { "region": "MI" }
                      },
                      {
                        "status_name": "Processing",
                        "status_datetime": "2026-12-17T16:42:02.000Z",
                        "event_name": "Processing",
                        "event_alt_description": "Evadibile",
                        "event_address": {}
                      },
                      {
                        "status_name": "Delivered",
                        "status_datetime": null,
                        "event_name": null,
                        "event_alt_description": null
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val result = direct.parseDhlSupplyChainResponse(payload) as TrackingFetchResult.Success
        assertEquals(Courier.DHL, result.detectedCourier)
        assertEquals(ShipmentStatus.INFO_RECEIVED, result.status)
        assertEquals("Evadibile", result.statusDetail)
        assertEquals("MI", result.lastLocation)
        assertEquals(2, result.events.size)
        assertNotNull(result.estimatedDeliveryEpochMs)
    }
}
