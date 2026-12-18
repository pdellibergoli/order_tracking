package com.paccotrack.app.data.tracking

import com.paccotrack.app.data.settings.UserSettings
import com.paccotrack.app.domain.model.Courier

/**
 * Routes tracking lookups through the modular provider stack based on user settings:
 * - For DHL Express, uses the official DHL Unified Tracking API whenever a DHL API key is configured
 * - AUTO mode prefers configured Official Carrier API / Aggregator API (17TRACK / Ship24), then Direct Courier adapters
 * - Strict modes honor user selection (AGGREGATOR_ONLY, DIRECT_ONLY)
 */
class TrackingProviderOrchestrator(
    private val seventeenTrackProvider: SeventeenTrackProvider,
    private val ship24Provider: Ship24Provider,
    private val directCourierProvider: DirectCourierProvider,
    private val dhlOfficialProvider: DhlOfficialProvider
) {

    suspend fun fetch(request: TrackingRequest, settings: UserSettings): TrackingFetchResult {
        // Public DHL Supply Chain MySC portal URLs work directly without any API key
        if (DirectCourierProvider.isDhlSupplyChainUrl(request.customTrackingUrl)) {
            return directCourierProvider.fetchTracking(request)
        }

        val aggregator = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> seventeenTrackProvider
            AggregatorType.SHIP24 -> ship24Provider
        }
        val hasAggregatorKey = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> settings.seventeenTrackApiKey.isNotBlank()
            AggregatorType.SHIP24 -> settings.ship24ApiKey.isNotBlank()
        }
        val hasDhlKey = request.courier == Courier.DHL && settings.dhlApiKey.isNotBlank()

        return when (settings.providerMode) {
            TrackingProviderMode.AGGREGATOR_ONLY -> {
                if (!hasAggregatorKey) {
                    TrackingFetchResult.Failure(
                        "Inserisci la tua API key ${settings.aggregatorType.labelIt} nelle Impostazioni."
                    )
                } else {
                    aggregator.fetchTracking(request)
                }
            }

            TrackingProviderMode.DIRECT_ONLY -> {
                if (hasDhlKey) {
                    dhlOfficialProvider.fetchTracking(request)
                } else {
                    directCourierProvider.fetchTracking(request)
                }
            }

            TrackingProviderMode.AUTO -> {
                // If the user configured the official free DHL API key, use it directly for DHL shipments
                if (hasDhlKey) {
                    val dhlRes = dhlOfficialProvider.fetchTracking(request)
                    if (dhlRes is TrackingFetchResult.Success) return dhlRes
                    if (hasAggregatorKey && (dhlRes !is TrackingFetchResult.Failure || !dhlRes.isAuthError)) {
                        val aggRes = aggregator.fetchTracking(request)
                        if (aggRes is TrackingFetchResult.Success) return aggRes
                    }
                    return dhlRes
                }

                if (hasAggregatorKey) {
                    val aggResult = aggregator.fetchTracking(request)
                    if (aggResult is TrackingFetchResult.Success) return aggResult
                    if (request.courier.supportsDirectConnector &&
                        (aggResult !is TrackingFetchResult.Failure || !aggResult.isAuthError)
                    ) {
                        val directRes = directCourierProvider.fetchTracking(request)
                        if (directRes is TrackingFetchResult.Success) return directRes
                    }
                    return aggResult
                }

                if (request.courier.supportsDirectConnector) {
                    directCourierProvider.fetchTracking(request)
                } else if (request.courier == Courier.DHL) {
                    TrackingFetchResult.Failure(
                        "Per DHL Express inserisci la DHL API Key (gratuita su developer.dhl.com) oppure una chiave 17TRACK / Ship24 nelle Impostazioni."
                    )
                } else {
                    TrackingFetchResult.Failure(
                        "Per ${request.courier.displayName} configura un'API key (17TRACK / Ship24) nelle Impostazioni oppure apri il sito ufficiale del corriere."
                    )
                }
            }
        }
    }
}
