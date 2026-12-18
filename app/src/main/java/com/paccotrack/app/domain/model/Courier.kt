package com.paccotrack.app.domain.model

import java.net.URLEncoder

enum class Courier(
    val code: String,
    val displayName: String,
    val shortCode: String,
    val brandColorHex: Long,
    val seventeenTrackCode: Int?,
    val ship24Code: String?,
    val supportsDirectConnector: Boolean,
    private val trackingUrlTemplate: String
) {
    POSTE_ITALIANE(
        code = "poste_italiane",
        displayName = "Poste Italiane / SDA",
        shortCode = "POSTE",
        brandColorHex = 0xFFFFCC00,
        seventeenTrackCode = 11011,
        ship24Code = "poste-italiane",
        supportsDirectConnector = true,
        trackingUrlTemplate = "https://www.poste.it/cerca/index.html#/risultati-spedizioni/%s"
    ),
    BRT(
        code = "brt",
        displayName = "BRT (Bartolini)",
        shortCode = "BRT",
        brandColorHex = 0xFFD50032,
        seventeenTrackCode = 100025,
        ship24Code = "brt-it",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://services.brt.it/it/tracking?lang=it&collo=%s"
    ),
    GLS(
        code = "gls",
        displayName = "GLS Italy",
        shortCode = "GLS",
        brandColorHex = 0xFF0038A8,
        seventeenTrackCode = 100046,
        ship24Code = "gls-italy",
        supportsDirectConnector = true,
        trackingUrlTemplate = "https://www.gls-italy.com/?option=com_gls&view=track_e_trace&mode=search&numero_spedizione=%s&tipo_codice=nazionale"
    ),
    DHL(
        code = "dhl",
        displayName = "DHL Express",
        shortCode = "DHL",
        brandColorHex = 0xFFFFCC00,
        seventeenTrackCode = 100001,
        ship24Code = "dhl",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://www.dhl.com/it-it/home/tracciabilita.html?tracking-id=%s"
    ),
    UPS(
        code = "ups",
        displayName = "UPS",
        shortCode = "UPS",
        brandColorHex = 0xFF351C15,
        seventeenTrackCode = 100002,
        ship24Code = "ups",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://www.ups.com/track?loc=it_IT&tracknum=%s"
    ),
    FEDEX(
        code = "fedex",
        displayName = "FedEx",
        shortCode = "FEDEX",
        brandColorHex = 0xFF4D148C,
        seventeenTrackCode = 100003,
        ship24Code = "fedex",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://www.fedex.com/fedextrack/?trknbr=%s"
    ),
    INPOST(
        code = "inpost",
        displayName = "InPost Italia",
        shortCode = "INPOST",
        brandColorHex = 0xFFFFCD00,
        seventeenTrackCode = 190466,
        ship24Code = "inpost-it",
        supportsDirectConnector = true,
        trackingUrlTemplate = "https://inpost.it/trova-il-tuo-pacco?number=%s"
    ),
    AMAZON(
        code = "amazon",
        displayName = "Amazon Logistics",
        shortCode = "AMZN",
        brandColorHex = 0xFFFF9900,
        seventeenTrackCode = 100143,
        ship24Code = "amazon-logistics",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://track.amazon.it/tracking/%s"
    ),
    TNT(
        code = "tnt",
        displayName = "TNT / FedEx Italia",
        shortCode = "TNT",
        brandColorHex = 0xFFFF6600,
        seventeenTrackCode = 100004,
        ship24Code = "tnt",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://www.tnt.it/tracking/Tracking.do?wt=%s"
    ),
    DPD(
        code = "dpd",
        displayName = "DPD",
        shortCode = "DPD",
        brandColorHex = 0xFFDC0032,
        seventeenTrackCode = 100010,
        ship24Code = "dpd",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://tracking.dpd.de/status/it_IT/parcel/%s"
    ),
    CAINIAO(
        code = "cainiao",
        displayName = "Cainiao / AliExpress",
        shortCode = "CN",
        brandColorHex = 0xFF1677FF,
        seventeenTrackCode = 190271,
        ship24Code = "cainiao",
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://global.cainiao.com/detail.htm?mailNoList=%s"
    ),
    INTERNATIONAL_POST(
        code = "international_post",
        displayName = "Poste Internazionali (UPU)",
        shortCode = "UPU",
        brandColorHex = 0xFF2E7D32,
        seventeenTrackCode = null,
        ship24Code = null,
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://t.17track.net/it#nums=%s"
    ),
    OTHER(
        code = "other",
        displayName = "Altro corriere",
        shortCode = "ALTRO",
        brandColorHex = 0xFF546E7A,
        seventeenTrackCode = null,
        ship24Code = null,
        supportsDirectConnector = false,
        trackingUrlTemplate = "https://t.17track.net/it#nums=%s"
    );

    fun trackingUrl(trackingNumber: String): String {
        val encoded = URLEncoder.encode(trackingNumber.trim(), "UTF-8")
        return trackingUrlTemplate.format(encoded)
    }

    companion object {
        fun fromCode(code: String?): Courier =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: OTHER

        fun fromSeventeenTrackCode(carrierId: Int?): Courier? =
            carrierId?.let { id -> entries.firstOrNull { it.seventeenTrackCode == id } }
    }
}
