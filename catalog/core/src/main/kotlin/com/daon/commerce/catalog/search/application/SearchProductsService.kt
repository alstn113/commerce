package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.daon.commerce.catalog.search.application.dto.SearchProductsQuery
import com.daon.commerce.catalog.search.application.dto.SearchProductsResult
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.daon.commerce.catalog.search.application.exception.SearchUnavailableException
import com.daon.commerce.catalog.search.application.port.IndexFreshnessPort
import com.daon.commerce.catalog.search.application.port.ProductConfirmationPort
import com.daon.commerce.catalog.search.application.port.ProductFallbackSearchPort
import com.daon.commerce.catalog.search.application.port.ProductSearchPort
import com.daon.commerce.catalog.search.domain.FallbackReason
import com.daon.commerce.catalog.search.domain.ProductSnapshot
import com.daon.commerce.catalog.search.domain.SearchCandidate
import com.daon.commerce.catalog.search.domain.SearchConfirmation
import com.daon.commerce.catalog.search.domain.SearchCriteria
import com.daon.commerce.catalog.search.domain.SearchCursor
import com.daon.commerce.catalog.search.domain.SearchNotice
import com.daon.commerce.catalog.search.domain.SearchSort
import com.daon.commerce.catalog.search.domain.SearchSource
import com.daon.commerce.catalog.search.domain.SearchedProduct
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class SearchProductsService(
    private val productSearchPort: ProductSearchPort,
    private val productConfirmationPort: ProductConfirmationPort,
    private val productFallbackSearchPort: ProductFallbackSearchPort,
    private val indexFreshnessPort: IndexFreshnessPort,
    private val searchPolicy: SearchPolicy,
    private val searchCursorCodec: SearchCursorCodec,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(query: SearchProductsQuery): SearchProductsResult {
        val queryHash = searchCursorCodec.hashOf(query)
        val cursor = query.cursor?.let { text -> searchCursorCodec.decode(text, queryHash) }
        if (cursor?.source == SearchSource.DATABASE) {
            return fallback(query, cursor, FallbackReason.CONTINUATION, queryHash)
        }
        try {
            return searchIndex(query, cursor, queryHash)
        } catch (exception: ProductSearchUnavailableException) {
            if (cursor != null) {
                throw InvalidCursorException("a search cursor cannot continue after falling back", exception)
            }
            log.warn("search falls back to the database: {}", exception.reason)
            return fallback(query, null, exception.reason, queryHash)
        }
    }

    private fun searchIndex(
        query: SearchProductsQuery,
        cursor: SearchCursor?,
        queryHash: String,
    ): SearchProductsResult {
        val criteria = SearchCriteria(
            keyword = query.keyword,
            category = query.category,
            minPrice = query.minPrice,
            maxPrice = query.maxPrice,
            sort = appliedSortOf(query),
        )
        val limit = searchPolicy.candidatesFor(query.size)
        val candidates = productSearchPort.search(criteria, cursor, limit)
        val snapshots = confirm(candidates)
        val items = mutableListOf<SearchedProduct>()
        var examined = 0
        var lastExamined: SearchCandidate? = null
        for (candidate in candidates) {
            if (items.size == query.size) {
                break
            }
            examined += 1
            lastExamined = candidate
            toItem(candidate, snapshots, criteria)?.let { item -> items += item }
        }
        val reachedEnd = examined == candidates.size && candidates.size < limit
        val nextCursor = lastExamined?.takeUnless { reachedEnd }?.let { candidate ->
            searchCursorCodec.encode(
                SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = queryHash,
                    primary = candidate.primarySortValue,
                    productId = candidate.productId,
                ),
            )
        }
        return SearchProductsResult(
            items = items,
            nextCursor = nextCursor,
            source = SearchSource.SEARCH,
            confirmation = if (snapshots == null) SearchConfirmation.UNAVAILABLE else SearchConfirmation.CONFIRMED,
            appliedSort = criteria.sort,
            fallbackReason = null,
            notice = null,
            indexLagSeconds = indexLagSeconds(),
        )
    }

    private fun appliedSortOf(query: SearchProductsQuery): SearchSort {
        if (query.keyword == null && query.sort == SearchSort.RELEVANCE) {
            return SearchSort.NEWEST
        }
        return query.sort
    }

    private fun confirm(candidates: List<SearchCandidate>): Map<Long, ProductSnapshot>? {
        if (candidates.isEmpty()) {
            return emptyMap()
        }
        try {
            return productConfirmationPort
                .confirm(candidates.map { candidate -> candidate.productId })
                .associateBy { snapshot -> snapshot.productId }
        } catch (exception: ProductSourceUnavailableException) {
            log.warn("candidates are returned unverified: {}", exception.message)
            return null
        }
    }

    private fun toItem(
        candidate: SearchCandidate,
        snapshots: Map<Long, ProductSnapshot>?,
        criteria: SearchCriteria,
    ): SearchedProduct? {
        if (snapshots == null) {
            return SearchedProduct(
                productId = candidate.productId,
                name = candidate.name,
                category = candidate.category,
                price = candidate.price,
                soldOut = null,
                verified = false,
            )
        }
        val snapshot = snapshots[candidate.productId]
        if (snapshot == null || !snapshot.isPurchasable || !criteria.accepts(snapshot.price)) {
            return null
        }
        return verifiedItem(snapshot)
    }

    private fun fallback(
        query: SearchProductsQuery,
        cursor: SearchCursor?,
        reason: FallbackReason,
        queryHash: String,
    ): SearchProductsResult {
        val keyword = query.keyword
        if (keyword == null || keyword.length < SearchPolicy.FALLBACK_MIN_KEYWORD_LENGTH) {
            return fallbackResult(
                items = emptyList(),
                nextCursor = null,
                reason = reason,
                notice = SearchNotice.QUERY_TOO_SHORT_FOR_FALLBACK,
            )
        }
        val criteria = SearchCriteria(
            keyword = keyword,
            category = query.category,
            minPrice = query.minPrice,
            maxPrice = query.maxPrice,
            sort = SearchSort.NEWEST,
        )
        val page = try {
            productFallbackSearchPort.search(criteria, cursor?.productId, query.size)
        } catch (exception: ProductSourceUnavailableException) {
            throw SearchUnavailableException("search and its database fallback are both unavailable", exception)
        }
        val nextCursor = page.nextBefore?.let { productId ->
            searchCursorCodec.encode(
                SearchCursor(
                    source = SearchSource.DATABASE,
                    queryHash = queryHash,
                    primary = null,
                    productId = productId,
                ),
            )
        }
        return fallbackResult(
            items = page.items.map { snapshot -> verifiedItem(snapshot) },
            nextCursor = nextCursor,
            reason = reason,
            notice = null,
        )
    }

    private fun fallbackResult(
        items: List<SearchedProduct>,
        nextCursor: String?,
        reason: FallbackReason,
        notice: SearchNotice?,
    ): SearchProductsResult {
        return SearchProductsResult(
            items = items,
            nextCursor = nextCursor,
            source = SearchSource.DATABASE,
            confirmation = SearchConfirmation.CONFIRMED,
            appliedSort = SearchSort.NEWEST,
            fallbackReason = reason,
            notice = notice,
            indexLagSeconds = null,
        )
    }

    private fun verifiedItem(snapshot: ProductSnapshot): SearchedProduct {
        return SearchedProduct(
            productId = snapshot.productId,
            name = snapshot.name,
            category = snapshot.category,
            price = snapshot.price,
            soldOut = false,
            verified = true,
        )
    }

    private fun indexLagSeconds(): Long? {
        val lastIndexedAt = indexFreshnessPort.lastIndexedOccurredAt() ?: return null
        return Duration.between(lastIndexedAt, clock.instant()).seconds.coerceAtLeast(0)
    }
}
