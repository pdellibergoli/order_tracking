package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingProviderParsingTest {

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun demoProviderAdvancesThroughDeliveryLifecycle() = runTest {
        val provider = DemoTrackingProvider()

        val stage0 = provider.fetchTracking(
            TrackingRequest("1Z999AA10123456784", Courier.UPS, isDemo = true, demoStage = 0)
        ) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.INFO_RECEIVED, stage0.status)

        val stage2 = provider.fetchTracking(
            TrackingRequest("1Z999AA10123456784", Courier.UPS, isDemo = true, demoStage = 1, advanceDemoStage = true)
        ) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.OUT_FOR_DELIVERY, stage2.status)
        assertEquals(2, stage2.nextDemoStage)

        val stage3 = provider.fetchTracking(
            TrackingRequest("1Z999AA10123456784", Courier.UPS, isDemo = true, demoStage = 2, advanceDemoStage = true)
        ) as TrackingFetchResult.Success
        assertEquals(ShipmentStatus.DELIVERED, stage3.status)
        assertTrue(stage3.events.size >= 5)
    }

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
    fun demoRefreshProducesIdenticalHashesWhenStageUnchanged() = runTest {
        val provider = DemoTrackingProvider()
        val anchor = 1_766_050_000_000L

        val first = provider.fetchTracking(
            TrackingRequest("1Z999AA10123456784", Courier.UPS, isDemo = true, demoStage = 1, anchorEpochMs = anchor)
        ) as TrackingFetchResult.Success
        val second = provider.fetchTracking(
            TrackingRequest("1Z999AA10123456784", Courier.UPS, isDemo = true, demoStage = 1, anchorEpochMs = anchor)
        ) as TrackingFetchResult.Success

        assertEquals(first.events.map { it.computeHash() }, second.events.map { it.computeHash() })
        assertEquals(first.events.map { it.semanticKey() }, second.events.map { it.semanticKey() })
        assertEquals(
            com.paccotrack.app.data.repository.ParcelRepository.computeStateFingerprint(
                first.status, first.statusDetail, first.lastLocation
            ),
            com.paccotrack.app.data.repository.ParcelRepository.computeStateFingerprint(
                second.status, second.statusDetail, second.lastLocation
            )
        )
    }
}
