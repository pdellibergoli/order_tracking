package com.paccotrack.app.domain.detection

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.CourierSuggestion
import com.paccotrack.app.domain.model.SuggestionConfidence

/**
 * Inspects a tracking code and returns ranked courier suggestions tailored for
 * Italian and international e-commerce carriers, plus smart clipboard extraction.
 */
object CourierDetector {

    private data class PatternRule(
        val courier: Courier,
        val regex: Regex,
        val confidence: SuggestionConfidence,
        val reason: String
    )

    private val rules: List<PatternRule> = listOf(
        // UPS
        PatternRule(
            courier = Courier.UPS,
            regex = Regex("^1Z[A-Z0-9]{16}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Formato standard UPS (1Z + 16 caratteri)"
        ),
        PatternRule(
            courier = Courier.UPS,
            regex = Regex("^(T\\d{10}|9\\d{17})$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "Codice numerico/T compatibile UPS"
        ),

        // Amazon Logistics
        PatternRule(
            courier = Courier.AMAZON,
            regex = Regex("^(TBA|TBM|TBC)\\d{12}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Prefisso TBA/TBM Amazon Logistics"
        ),
        PatternRule(
            courier = Courier.AMAZON,
            regex = Regex("^IT\\d{10,12}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice Amazon Logistics Italia (IT + 10-12 cifre)"
        ),
        PatternRule(
            courier = Courier.AMAZON,
            regex = Regex("^DE\\d{10}$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "Codice Amazon Logistics EU"
        ),

        // InPost Italia / Locker
        PatternRule(
            courier = Courier.INPOST,
            regex = Regex("^\\d{24}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice locker InPost a 24 cifre"
        ),
        PatternRule(
            courier = Courier.INPOST,
            regex = Regex("^(INP|IT)\\d{14,22}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice spedizione InPost Italia"
        ),

        // Poste Italiane / SDA
        PatternRule(
            courier = Courier.POSTE_ITALIANE,
            regex = Regex("^[A-Z]{2}\\d{9}IT$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice internazionale UPU Poste Italiane (...IT)"
        ),
        PatternRule(
            courier = Courier.POSTE_ITALIANE,
            regex = Regex("^(3UW|28[A-Z0-9]|5P|1D|05|38|39|40)[A-Z0-9]{9,13}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Prefisso tipico Poste Italiane / SDA"
        ),
        PatternRule(
            courier = Courier.POSTE_ITALIANE,
            regex = Regex("^[0-9]{12,13}$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "Formato numerico compatibile Poste / Crono"
        ),
        PatternRule(
            courier = Courier.POSTE_ITALIANE,
            regex = Regex("^[A-Z0-9]{13}$"),
            confidence = SuggestionConfidence.LOW,
            reason = "Codice alfanumerico a 13 caratteri (SDA/Poste)"
        ),

        // GLS Italy
        PatternRule(
            courier = Courier.GLS,
            regex = Regex("^[A-Z]{2}\\d{9}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Sigla sede + 9 cifre tipica GLS Italy"
        ),
        PatternRule(
            courier = Courier.GLS,
            regex = Regex("^[A-Z]\\d{9}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Prefisso sede + 9 cifre GLS Italy"
        ),
        PatternRule(
            courier = Courier.GLS,
            regex = Regex("^\\d{11,12}$"),
            confidence = SuggestionConfidence.LOW,
            reason = "Lunghezza compatibile con collo GLS"
        ),

        // BRT (Bartolini)
        PatternRule(
            courier = Courier.BRT,
            regex = Regex("^BRT[A-Z0-9]{9,16}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Prefisso esplicito BRT"
        ),
        PatternRule(
            courier = Courier.BRT,
            regex = Regex("^\\d{15}$|^\\d{19}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Segnacollo BRT a 15 o 19 cifre"
        ),
        PatternRule(
            courier = Courier.BRT,
            regex = Regex("^\\d{12}$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "ID collo BRT a 12 cifre"
        ),

        // DHL
        PatternRule(
            courier = Courier.DHL,
            regex = Regex("^(JJD\\d{14,18}|JD\\d{18}|0034\\d{16}|GM\\d{16})$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Formato DHL eCommerce / Paket"
        ),
        PatternRule(
            courier = Courier.DHL,
            regex = Regex("^\\d{10}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Waybill DHL Express a 10 cifre"
        ),

        // FedEx
        PatternRule(
            courier = Courier.FEDEX,
            regex = Regex("^(96\\d{18,20}|02\\d{18}|\\d{20}|\\d{22})$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice esteso FedEx (20-22 cifre)"
        ),
        PatternRule(
            courier = Courier.FEDEX,
            regex = Regex("^\\d{12}$|^\\d{15}$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "Formato numerico FedEx (12 o 15 cifre)"
        ),

        // TNT
        PatternRule(
            courier = Courier.TNT,
            regex = Regex("^(GD\\d{9}WW|MY\\d{8})$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Formato standard TNT"
        ),
        PatternRule(
            courier = Courier.TNT,
            regex = Regex("^\\d{9}$"),
            confidence = SuggestionConfidence.MEDIUM,
            reason = "Lettera di vettura TNT a 9 cifre"
        ),

        // DPD
        PatternRule(
            courier = Courier.DPD,
            regex = Regex("^\\d{14}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Numero pacco DPD a 14 cifre"
        ),

        // Cainiao / AliExpress
        PatternRule(
            courier = Courier.CAINIAO,
            regex = Regex("^(LP\\d{14,16}|YT\\d{16}|SY\\d{11,13}|CAINIAO[A-Z0-9]{6,}|CNITA[A-Z0-9]{8,})$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Formato Cainiao / Yanwen / AliExpress"
        ),
        PatternRule(
            courier = Courier.CAINIAO,
            regex = Regex("^[A-Z]{2}\\d{9}CN$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Spedizione postale dalla Cina (...CN)"
        ),

        // Generic International UPU S10 (non-IT, non-CN)
        PatternRule(
            courier = Courier.INTERNATIONAL_POST,
            regex = Regex("^[A-Z]{2}\\d{9}(?!IT|CN)[A-Z]{2}$"),
            confidence = SuggestionConfidence.HIGH,
            reason = "Codice postale internazionale standard S10"
        )
    )

    fun normalize(raw: String): String =
        raw.trim()
            .replace(Regex("[\\s\\-_]+"), "")
            .uppercase()

    /**
     * Suggests up to [maxSuggestions] matching couriers ordered by confidence.
     */
    fun suggest(rawTrackingNumber: String, maxSuggestions: Int = 4): List<CourierSuggestion> {
        val code = normalize(rawTrackingNumber)
        if (code.length < 6) return emptyList()

        val bestByCourier = LinkedHashMap<Courier, CourierSuggestion>()
        for (rule in rules) {
            if (rule.regex.matches(code)) {
                val existing = bestByCourier[rule.courier]
                if (existing == null || rule.confidence.score > existing.confidence.score) {
                    bestByCourier[rule.courier] = CourierSuggestion(
                        courier = rule.courier,
                        confidence = rule.confidence,
                        reason = rule.reason
                    )
                }
            }
        }

        return bestByCourier.values
            .sortedWith(
                compareByDescending<CourierSuggestion> { it.confidence.score }
                    .thenBy { it.courier.ordinal }
            )
            .take(maxSuggestions)
    }

    /**
     * Extracts the most likely tracking code from arbitrary clipboard text
     * (e.g. an SMS, email notification, or courier URL).
     */
    fun extractTrackingCandidateFromText(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()

        // If the entire clipboard is already a clean tracking code (allowing short grouped spaces/dashes)
        val normalizedWhole = normalize(trimmed)
        val hasProseWords = Regex("\\b[A-Za-z]{5,}\\b").containsMatchIn(trimmed) &&
            !normalizedWhole.startsWith("CAINIAO") &&
            !normalizedWhole.startsWith("CNITA")
        if (!hasProseWords &&
            normalizedWhole.length in 8..30 &&
            normalizedWhole.all { it.isLetterOrDigit() } &&
            normalizedWhole.count { it.isDigit() } >= 6 &&
            !trimmed.contains("http", ignoreCase = true)
        ) {
            return normalizedWhole
        }

        // Otherwise tokenize and pick the highest-confidence tracking candidate
        val tokenRegex = Regex("[A-Za-z0-9][A-Za-z0-9\\-]{7,29}")
        val candidates = tokenRegex.findAll(trimmed)
            .map { normalize(it.value) }
            .filter { token ->
                token.length in 8..30 &&
                    token.count { it.isDigit() } >= 6 &&
                    !token.startsWith("HTTP") &&
                    !token.startsWith("WWW")
            }
            .distinct()
            .toList()

        return candidates.maxByOrNull { candidate ->
            val topSuggestion = suggest(candidate, maxSuggestions = 1).firstOrNull()
            (topSuggestion?.confidence?.score ?: 0) * 100 + candidate.length
        }
    }
}
