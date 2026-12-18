package com.paccotrack.app.domain.detection

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.SuggestionConfidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourierDetectorTest {

    @Test
    fun detectsUpsWithHighConfidence() {
        val suggestions = CourierDetector.suggest("1Z 999 AA1 01 2345 6784")
        assertTrue(suggestions.isNotEmpty())
        assertEquals(Courier.UPS, suggestions.first().courier)
        assertEquals(SuggestionConfidence.HIGH, suggestions.first().confidence)
    }

    @Test
    fun detectsPosteItalianeUpuAndDomesticCodes() {
        val upu = CourierDetector.suggest("CR123456789IT")
        assertEquals(Courier.POSTE_ITALIANE, upu.first().courier)
        assertEquals(SuggestionConfidence.HIGH, upu.first().confidence)

        val domestic = CourierDetector.suggest("3UW8492018492")
        assertEquals(Courier.POSTE_ITALIANE, domestic.first().courier)
        assertEquals(SuggestionConfidence.HIGH, domestic.first().confidence)
    }

    @Test
    fun detectsGlsItalyDepotFormat() {
        val suggestions = CourierDetector.suggest("MI482910384")
        assertEquals(Courier.GLS, suggestions.first().courier)
        assertEquals(SuggestionConfidence.HIGH, suggestions.first().confidence)
    }

    @Test
    fun detectsInPost24DigitLockerCode() {
        val suggestions = CourierDetector.suggest("641234567890123456789012")
        assertEquals(Courier.INPOST, suggestions.first().courier)
        assertEquals(SuggestionConfidence.HIGH, suggestions.first().confidence)
    }

    @Test
    fun detectsAmazonLogisticsAndDhl() {
        val amazon = CourierDetector.suggest("TBA123456789012")
        assertEquals(Courier.AMAZON, amazon.first().courier)

        val dhl = CourierDetector.suggest("9283746510")
        assertEquals(Courier.DHL, dhl.first().courier)
    }

    @Test
    fun suggestsMultipleCouriersForAmbiguous12DigitCode() {
        val suggestions = CourierDetector.suggest("123456789012")
        val couriers = suggestions.map { it.courier }
        assertTrue(suggestions.size >= 3)
        assertTrue(Courier.POSTE_ITALIANE in couriers)
        assertTrue(Courier.BRT in couriers)
        assertTrue(Courier.FEDEX in couriers)
    }

    @Test
    fun extractsTrackingCodeFromSmsClipboardText() {
        val sms = "Ciao! Il tuo ordine è stato spedito con UPS. Codice: 1Z999AA10123456784. Consegna prevista domani."
        val extracted = CourierDetector.extractTrackingCandidateFromText(sms)
        assertEquals("1Z999AA10123456784", extracted)
    }

    @Test
    fun returnsNullForPlainNonTrackingClipboardText() {
        assertNull(CourierDetector.extractTrackingCandidateFromText("Ci vediamo stasera alle 20"))
        assertNotNull(CourierDetector.extractTrackingCandidateFromText("MI482910384"))
    }
}
