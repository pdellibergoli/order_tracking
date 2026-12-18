package com.paccotrack.app.domain.model

enum class ShipmentStatus(
    val labelIt: String,
    val shortLabelIt: String,
    val progressStep: Int,
    val isHighPriorityAlert: Boolean
) {
    OUT_FOR_DELIVERY(
        labelIt = "In consegna",
        shortLabelIt = "In consegna",
        progressStep = 3,
        isHighPriorityAlert = true
    ),
    READY_FOR_PICKUP(
        labelIt = "Pronto per il ritiro",
        shortLabelIt = "Da ritirare",
        progressStep = 3,
        isHighPriorityAlert = true
    ),
    EXCEPTION(
        labelIt = "Eccezione / Giacenza",
        shortLabelIt = "Attenzione",
        progressStep = 2,
        isHighPriorityAlert = true
    ),
    IN_TRANSIT(
        labelIt = "In transito",
        shortLabelIt = "In transito",
        progressStep = 2,
        isHighPriorityAlert = false
    ),
    INFO_RECEIVED(
        labelIt = "Etichetta creata",
        shortLabelIt = "Preparazione",
        progressStep = 1,
        isHighPriorityAlert = false
    ),
    PENDING(
        labelIt = "In attesa di dati",
        shortLabelIt = "In attesa",
        progressStep = 0,
        isHighPriorityAlert = false
    ),
    DELIVERED(
        labelIt = "Consegnato",
        shortLabelIt = "Consegnato",
        progressStep = 4,
        isHighPriorityAlert = true
    );

    companion object {
        fun fromCode(code: String?): ShipmentStatus =
            entries.firstOrNull { it.name.equals(code, ignoreCase = true) } ?: PENDING
    }
}
