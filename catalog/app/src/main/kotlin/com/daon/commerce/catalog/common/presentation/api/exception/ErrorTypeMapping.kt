package com.daon.commerce.catalog.common.presentation.api.exception

import com.daon.commerce.catalog.common.application.exception.BaseException
import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.daon.commerce.catalog.indexing.application.exception.ConsumerStopTimeoutException
import com.daon.commerce.catalog.indexing.application.exception.IndexOverloadedException
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.application.exception.InvalidProductEventException
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.daon.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.daon.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.catalog.ranking.application.exception.RankingStorageFullException
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.application.exception.ProductSearchRejectedException
import com.daon.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.daon.commerce.catalog.search.application.exception.SearchUnavailableException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is PopularUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is OrderUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is InvalidOrderSaleException -> ErrorType.INTERNAL_SERVER_ERROR
        is RankingStorageFullException -> ErrorType.INTERNAL_SERVER_ERROR
        is InvalidCursorException -> ErrorType.INVALID_CURSOR
        is SearchUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        is ProductSearchUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        is ProductSourceUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        is ProductSearchRejectedException -> ErrorType.INTERNAL_SERVER_ERROR
        is InvalidProductEventException -> ErrorType.INTERNAL_SERVER_ERROR
        is IndexUnavailableException -> ErrorType.INTERNAL_SERVER_ERROR
        is IndexOverloadedException -> ErrorType.INTERNAL_SERVER_ERROR
        is ReindexAlreadyRunningException -> ErrorType.INTERNAL_SERVER_ERROR
        is ReindexFailedException -> ErrorType.INTERNAL_SERVER_ERROR
        is ConsumerStopTimeoutException -> ErrorType.INTERNAL_SERVER_ERROR
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
