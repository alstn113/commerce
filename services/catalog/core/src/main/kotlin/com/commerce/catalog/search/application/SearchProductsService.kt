package com.commerce.catalog.search.application

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.search.application.dto.FallbackSearchQuery
import com.commerce.catalog.search.application.dto.SearchProductsQuery
import com.commerce.catalog.search.application.dto.SearchProductsResult
import com.commerce.catalog.search.application.exception.InvalidCursorException
import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.application.exception.SearchUnavailableException
import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.ProductSnapshot
import com.commerce.catalog.search.domain.SearchCandidate
import com.commerce.catalog.search.domain.SearchConfirmation
import com.commerce.catalog.search.domain.SearchCriteria
import com.commerce.catalog.search.domain.SearchCursor
import com.commerce.catalog.search.domain.SearchNotice
import com.commerce.catalog.search.domain.SearchSort
import com.commerce.catalog.search.domain.SearchSource
import com.commerce.catalog.search.domain.SearchedProduct
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class SearchProductsService(
    private val productSearcher: ProductSearcher,
    private val productConfirmer: ProductConfirmer,
    private val productFallbackSearcher: ProductFallbackSearcher,
    private val searchPolicy: SearchPolicy,
    private val searchCursorCodec: SearchCursorCodec,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(query: SearchProductsQuery): SearchProductsResult {
        val queryHash = searchCursorCodec.hashOf(query)
        val cursor = query.cursor?.let { text -> searchCursorCodec.decode(text, queryHash) }
        if (cursor?.source == SearchSource.DATABASE) {
            requireSearchUnavailable(query)
            return fallback(query, cursor, FallbackReason.CONTINUATION, queryHash)
        }
        try {
            return searchIndex(query, cursor, queryHash)
        } catch (exception: ProductSearchUnavailableException) {
            if (cursor != null) {
                throw InvalidCursorException("a search cursor cannot continue after falling back", exception)
            }
            // 왜: 폴백까지 실패하면 503의 WARN 한 건을 GlobalExceptionHandler가 남기므로 폴백이 성공했을 때만 남김
            val result = fallback(query, null, exception.reason, queryHash)
            log.warn("search fell back to the database: {}", exception.reason)
            return result
        }
    }

    private fun searchIndex(
        query: SearchProductsQuery,
        cursor: SearchCursor?,
        queryHash: String,
    ): SearchProductsResult {
        val criteria = indexCriteriaOf(query)
        val limit = searchPolicy.candidatesFor(query.size)
        val candidates = productSearcher.search(criteria, cursor, limit)
        val snapshots = confirm(candidates)
        val items = mutableListOf<SearchedProduct>()
        var examinedCount = 0
        for (candidate in candidates) {
            if (items.size == query.size) {
                break
            }
            examinedCount += 1
            val item = toItem(candidate, snapshots, criteria) ?: continue
            items += item
        }
        val hasMoreCandidates = examinedCount < candidates.size || candidates.size >= limit
        // 왜: 후보가 모두 걸러진 페이지도 다음 조회에서 같은 후보를 건너뛰어야 함
        val lastExaminedCandidate = candidates.getOrNull(examinedCount - 1)
        val nextCursor = if (hasMoreCandidates && lastExaminedCandidate != null) {
            searchCursorCodec.encode(
                SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = queryHash,
                    primary = lastExaminedCandidate.primarySortValue,
                    productId = lastExaminedCandidate.productId,
                ),
            )
        } else {
            null
        }
        return SearchProductsResult(
            items = items,
            nextCursor = nextCursor,
            source = SearchSource.SEARCH,
            confirmation = if (snapshots == null) SearchConfirmation.UNAVAILABLE else SearchConfirmation.CONFIRMED,
            appliedSort = criteria.sort,
            fallbackReason = null,
            notice = null,
        )
    }

    // 왜: 커서에 서명이 없어 DB 커서를 클라이언트가 만들 수 있으므로, 검색이 정말 안 될 때만 받아 order DB 부하를 못 만들게 함
    private fun requireSearchUnavailable(query: SearchProductsQuery) {
        try {
            productSearcher.search(indexCriteriaOf(query), null, PROBE_LIMIT)
        } catch (exception: ProductSearchUnavailableException) {
            return
        }
        throw InvalidCursorException("a database cursor cannot be used while the search index is available")
    }

    private fun indexCriteriaOf(query: SearchProductsQuery): SearchCriteria {
        return SearchCriteria(
            keyword = query.keyword,
            category = query.category,
            minPrice = query.minPrice,
            maxPrice = query.maxPrice,
            sort = appliedSortOf(query),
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
            return productConfirmer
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
        val fallbackQuery = FallbackSearchQuery(
            keyword = keyword,
            category = query.category,
            minPrice = query.minPrice,
            maxPrice = query.maxPrice,
            before = cursor?.productId,
            size = query.size,
        )
        val page = try {
            productFallbackSearcher.search(fallbackQuery)
        } catch (exception: ProductSourceUnavailableException) {
            throw SearchUnavailableException(
                "search ($reason) and its database fallback are both unavailable",
                exception,
            )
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

    companion object {
        private const val PROBE_LIMIT = 1
    }
}
