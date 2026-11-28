package com.daon.commerce.catalog.search.infra.opensearch

import com.daon.commerce.catalog.common.infra.opensearch.ProductIndexNames
import com.daon.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.daon.commerce.catalog.search.application.port.IndexFreshnessPort
import org.apache.hc.client5.http.config.RequestConfig
import org.apache.hc.core5.util.Timeout
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch._types.OpenSearchException
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Options
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Component
class OpenSearchIndexFreshnessAdapter(openSearchClient: OpenSearchClient, openSearchProperties: OpenSearchProperties) :
    IndexFreshnessPort {
    private val log = LoggerFactory.getLogger(javaClass)
    private val searchClient = openSearchClient.withTransportOptions(
        ApacheHttpClient5Options
            .DEFAULT
            .toBuilder()
            .setRequestConfig(
                RequestConfig
                    .custom()
                    .setResponseTimeout(Timeout.of(openSearchProperties.searchTimeout))
                    .setConnectionRequestTimeout(Timeout.of(openSearchProperties.connectionRequestTimeout))
                    .build(),
            ).build(),
    )
    private val cached = AtomicReference(CachedValue(expiresAtNanos = System.nanoTime(), value = null))
    private val refreshing = AtomicBoolean(false)

    override fun lastIndexedOccurredAt(): Instant? {
        val current = cached.get()
        if (System.nanoTime() - current.expiresAtNanos < 0 || !refreshing.compareAndSet(false, true)) {
            return current.value
        }
        try {
            val value = read()
            cached.set(CachedValue(expiresAtNanos = System.nanoTime() + CACHE_TTL.toNanos(), value = value))
            return value
        } finally {
            refreshing.set(false)
        }
    }

    private fun read(): Instant? {
        try {
            val response = searchClient.search(
                { request ->
                    request
                        .index(ProductIndexNames.WRITE_ALIAS)
                        .size(0)
                        .aggregations(AGGREGATION_NAME) { aggregation ->
                            aggregation.max { max -> max.field("occurredAt") }
                        }
                },
                Void::class.java,
            )
            if (response.timedOut() || response.shards().failed() > 0) {
                return null
            }
            val millis = response.aggregations()[AGGREGATION_NAME]?.max()?.value() ?: return null
            if (millis.isNaN() || millis.isInfinite()) {
                return null
            }
            return Instant.ofEpochMilli(millis.toLong())
        } catch (exception: OpenSearchException) {
            log.warn("index freshness is unknown: {}", exception.status())
            return null
        } catch (exception: IOException) {
            log.warn("index freshness is unknown: {}", exception.javaClass.simpleName)
            return null
        } catch (exception: RuntimeException) {
            log.warn("index freshness is unknown: {}", exception.javaClass.simpleName)
            return null
        }
    }

    private class CachedValue(val expiresAtNanos: Long, val value: Instant?)

    companion object {
        private const val AGGREGATION_NAME = "lastOccurredAt"
        private val CACHE_TTL: Duration = Duration.ofSeconds(5)
    }
}
