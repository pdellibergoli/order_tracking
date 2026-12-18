package com.paccotrack.app.data.tracking

import com.paccotrack.app.data.settings.UserSettings

/**
 * Routes tracking lookups through the modular provider stack based on user settings:
 * - AUTO mode prefers configured Aggregator API (17TRACK / Ship24) and falls back to Direct Courier adapters
 * - Strict modes honor user selection (AGGREGATOR_ONLY, DIRECT_ONLY)
 */
class TrackingProviderOrchestrator(
    private val seventeenTrackProvider: SeventeenTrackProvider,
    private val ship24Provider: Ship24Provider,
    private val directCourierProvider: DirectCourierProvider
) {

    suspend fun fetch(request: TrackingRequest, settings: UserSettings): TrackingFetchResult {
        val aggregator = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> seventeenTrackProvider
            AggregatorType.SHIP24 -> ship24Provider
        }
        val hasAggregatorKey = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> settings.seventeenTrackApiKey.isNotBlank()
            AggregatorType.SHIP24 -> settings.ship24ApiKey.isNotBlank()
        }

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
                directCourierProvider.fetchTracking(request)
            }

            TrackingProviderMode.AUTO -> {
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
                } else {
                    TrackingFetchResult.Failure(
                        "Per ${request.courier.displayName} configura un'API key (17TRACK / Ship24) nelle Impostazioni oppure apri il sito ufficiale del corriere."
                    )
                }
            }
        }
    }
}
