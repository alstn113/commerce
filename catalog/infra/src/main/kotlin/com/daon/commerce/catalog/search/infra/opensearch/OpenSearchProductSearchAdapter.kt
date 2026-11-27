package com.daon.commerce.catalog.search.infra.opensearch

import com.daon.commerce.catalog.common.infra.opensearch.ProductIndexNames
import com.daon.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.application.exception.ProductSearchRejectedException
import com.daon.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.daon.commerce.catalog.search.application.port.ProductSearchPort
import com.daon.commerce.catalog.search.domain.FallbackReason
import com.daon.commerce.catalog.search.domain.SearchCandidate
import com.daon.commerce.catalog.search.domain.SearchCriteria
import com.daon.commerce.catalog.search.domain.SearchCursor
import com.daon.commerce.catalog.search.domain.SearchSort
import com.daon.commerce.catalog.search.infra.opensearch.dto.ProductSource
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.apache.hc.client5.http.config.RequestConfig
import org.apache.hc.core5.util.Timeout
import org.opensearch.client.json.JsonData
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch._types.FieldValue
import org.opensearch.client.opensearch._types.OpenSearchException
import org.opensearch.client.opensearch._types.SortOptions
import org.opensearch.client.opensearch._types.SortOrder
import org.opensearch.client.opensearch._types.query_dsl.Operator
import org.opensearch.client.opensearch._types.query_dsl.Query
import org.opensearch.client.opensearch.core.SearchRequest
import org.opensearch.client.opensearch.core.SearchResponse
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Options
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

@Component
class OpenSearchProductSearchAdapter(
    openSearchClient: OpenSearchClient,
    openSearchProperties: OpenSearchProperties,
    circuitBreakerRegistry: CircuitBreakerRegistry,
) : ProductSearchPort {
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
    private val serverTimeoutMillis = (openSearchProperties.searchTimeout.toMillis() * SERVER_TIMEOUT_RATIO).toLong()
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun search(
        criteria: SearchCriteria,
        after: SearchCursor?,
        limit: Int,
    ): List<SearchCandidate> {
        val request = requestOf(criteria, after, limit)
        try {
            val response = circuitBreaker.executeSupplier { execute(request) }
            return response.hits().hits().map { hit -> candidateOf(criteria.sort, hit.source(), hit.sort()) }
        } catch (exception: CallNotPermittedException) {
            throw ProductSearchUnavailableException(FallbackReason.CIRCUIT_OPEN, exception)
        }
    }

    private fun execute(request: SearchRequest): SearchResponse<ProductSource> {
        val response = try {
            searchClient.search(request, ProductSource::class.java)
        } catch (exception: OpenSearchException) {
            throw translate(exception)
        } catch (exception: IOException) {
            throw ProductSearchUnavailableException(reasonOf(exception), exception)
        } catch (exception: RuntimeException) {
            throw ProductSearchUnavailableException(reasonOf(exception), exception)
        }
        if (response.timedOut()) {
            throw ProductSearchUnavailableException(FallbackReason.TIMEOUT)
        }
        return response
    }

    private fun translate(exception: OpenSearchException): RuntimeException {
        return when {
            exception.status() == STATUS_NOT_FOUND -> ProductSearchUnavailableException(
                FallbackReason.INDEX_MISSING,
                exception,
            )

            exception.status() == STATUS_BAD_REQUEST -> ProductSearchRejectedException(
                "the search query was rejected: ${exception.error().type()}",
                exception,
            )

            else -> ProductSearchUnavailableException(FallbackReason.ERROR, exception)
        }
    }

    private fun reasonOf(exception: Exception): FallbackReason {
        val isTimeout = generateSequence<Throwable>(exception) { cause -> cause.cause }
            .any { cause -> cause is SocketTimeoutException || cause is TimeoutException }
        return if (isTimeout) FallbackReason.TIMEOUT else FallbackReason.ERROR
    }

    private fun requestOf(
        criteria: SearchCriteria,
        after: SearchCursor?,
        limit: Int,
    ): SearchRequest {
        return SearchRequest.of { request ->
            request
                .index(ProductIndexNames.VISIBLE_ALIAS)
                .query(queryOf(criteria))
                .sort(sortsOf(criteria.sort))
                .size(limit)
                .trackTotalHits { track -> track.enabled(false) }
                .timeout("${serverTimeoutMillis}ms")
                .source { source -> source.filter { filter -> filter.includes(SOURCE_FIELDS) } }
            if (after != null) {
                request.searchAfter(searchAfterOf(criteria.sort, after))
            }
            request
        }
    }

    private fun queryOf(criteria: SearchCriteria): Query {
        return Query.of { query ->
            query.bool { bool ->
                criteria.keyword?.let { keyword ->
                    bool.must { must ->
                        must.multiMatch { multiMatch ->
                            multiMatch
                                .query(keyword)
                                .fields(NAME_FIELDS)
                                .operator(Operator.And)
                        }
                    }
                }
                criteria.category?.let { category ->
                    bool.filter { filter ->
                        filter.term { term -> term.field("category").value { value -> value.stringValue(category) } }
                    }
                }
                if (criteria.minPrice != null || criteria.maxPrice != null) {
                    bool.filter { filter ->
                        filter.range { range ->
                            range.field("price")
                            criteria.minPrice?.let { minPrice -> range.gte(JsonData.of(minPrice)) }
                            criteria.maxPrice?.let { maxPrice -> range.lte(JsonData.of(maxPrice)) }
                            range
                        }
                    }
                }
                bool
            }
        }
    }

    private fun sortsOf(sort: SearchSort): List<SortOptions> {
        val productIdAscending = sortOn("productId", SortOrder.Asc)
        return when (sort) {
            SearchSort.RELEVANCE -> listOf(
                SortOptions.of { options -> options.score { score -> score.order(SortOrder.Desc) } },
                productIdAscending,
            )

            SearchSort.PRICE_ASC -> listOf(sortOn("price", SortOrder.Asc), productIdAscending)

            SearchSort.PRICE_DESC -> listOf(sortOn("price", SortOrder.Desc), productIdAscending)

            SearchSort.NEWEST -> listOf(sortOn("productId", SortOrder.Desc))
        }
    }

    private fun sortOn(
        field: String,
        order: SortOrder,
    ): SortOptions {
        return SortOptions.of { options -> options.field { fieldSort -> fieldSort.field(field).order(order) } }
    }

    private fun searchAfterOf(
        sort: SearchSort,
        cursor: SearchCursor,
    ): List<FieldValue> {
        val productId = FieldValue.of(cursor.productId)
        if (sort == SearchSort.NEWEST) {
            return listOf(productId)
        }
        val primary = cursor.primary ?: throw InvalidCursorException("cursor has no sort value")
        val primaryValue = if (sort == SearchSort.RELEVANCE) {
            FieldValue.of(primary.toDoubleOrNull() ?: throw InvalidCursorException("cursor has an invalid score"))
        } else {
            FieldValue.of(primary.toLongOrNull() ?: throw InvalidCursorException("cursor has an invalid price"))
        }
        return listOf(primaryValue, productId)
    }

    private fun candidateOf(
        sort: SearchSort,
        source: ProductSource?,
        sortValues: List<FieldValue>,
    ): SearchCandidate {
        val product = checkNotNull(source) { "search hit has no source" }
        return SearchCandidate(
            productId = product.productId,
            name = product.name,
            category = product.category,
            price = product.price,
            primarySortValue = if (sort == SearchSort.NEWEST) null else sortValues.firstOrNull()?._toJsonString(),
        )
    }

    companion object {
        const val CIRCUIT_BREAKER = "opensearch-search"
        private const val STATUS_NOT_FOUND = 404
        private const val STATUS_BAD_REQUEST = 400
        private const val SERVER_TIMEOUT_RATIO = 0.8
        private val SOURCE_FIELDS = listOf("productId", "name", "category", "price")
        private val NAME_FIELDS = listOf("name^3", "name.keyword^5")
    }
}
