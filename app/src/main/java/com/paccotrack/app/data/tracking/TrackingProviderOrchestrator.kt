package com.paccotrack.app.data.tracking

import com.paccotrack.app.data.settings.UserSettings

/**
 * Routes tracking lookups through the modular provider stack based on user settings:
 * - Demo parcels always use DemoTrackingProvider
 * - AUTO mode prefers configured Aggregator API -> Direct Courier adapter -> optional Demo fallback
 * - Strict modes honor user selection (AGGREGATOR_ONLY, DIRECT_ONLY, DEMO)
 */
class TrackingProviderOrchestrator(
    private val seventeenTrackProvider: SeventeenTrackProvider,
    private val ship24Provider: Ship24Provider,
    private val directCourierProvider: DirectCourierProvider,
    private val demoTrackingProvider: DemoTrackingProvider
) {

    suspend fun fetch(request: TrackingRequest, settings: UserSettings): TrackingFetchResult {
        if (request.isDemo || settings.providerMode == TrackingProviderMode.DEMO) {
            return demoTrackingProvider.fetchTracking(request)
        }

        val aggregator = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> seventeenTrackProvider
            AggregatorType.SHIP24 -> ship24Provider
        }
        val hasAggregatorKey = when (settings.aggregatorType) {
            AggregatorType.SEVENTEEN_TRACK -> settings.seventeenTrackApiKey.isNotBlank()
            AggregatorType.SHIP24 -> settings.ship24ApiKey.isNotBlank()
        }

        return when (settings.providerMode) {
            TrackingProviderMode.DEMO -> demoTrackingProvider.fetchTracking(request)

            TrackingProviderMode.AGGREGATOR_ONLY -> {
                if (!hasAggregatorKey) {
                    TrackingFetchResult.Failure(
                        "Inserisci la tua API key ${settings.aggregatorType.labelIt} nelle Impostazioni oppure attiva la Modalità Demo."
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
                    // If aggregator fails (not auth error), try direct connector if supported
                    if (request.courier.supportsDirectConnector &&
                        (aggResult !is TrackingFetchResult.Failure || !aggResult.isAuthError)
                    ) {
                        val directRes = directCourierProvider.fetchTracking(request)
                        if (directRes is TrackingFetchResult.Success) return directRes
                    }
                    return aggResult
                }

                // No aggregator key configured: try direct connector first
                if (request.courier.supportsDirectConnector) {
                    val directRes = directCourierProvider.fetchTracking(request)
                    if (directRes is TrackingFetchResult.Success) return directRes
                    if (settings.demoFallbackEnabled) {
                        return demoTrackingProvider.fetchTracking(request)
                    }
                    return directRes
                }

                // Courier has no direct connector and no aggregator key set
                if (settings.demoFallbackEnabled) {
                    demoTrackingProvider.fetchTracking(request)
                } else {
                    TrackingFetchResult.Failure(
                        "Per ${request.courier.displayName} configura un'API key (17TRACK / Ship24) nelle Impostazioni, attiva il fallback Demo o apri il sito ufficiale."
                    )
                }
            }
        }
    }
}
