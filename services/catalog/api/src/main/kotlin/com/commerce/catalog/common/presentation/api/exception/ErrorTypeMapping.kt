package com.commerce.catalog.common.presentation.api.exception

import com.commerce.catalog.common.application.exception.BaseException
import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.commerce.catalog.search.application.exception.InvalidCursorException
import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.application.exception.SearchUnavailableException

fun errorTypeOf(exception: BaseException): ErrorType? {
    return when (exception) {
        is PopularUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is OrderUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is InvalidCursorException -> ErrorType.INVALID_CURSOR
        is SearchUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        is ProductSearchUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        is ProductSourceUnavailableException -> ErrorType.SEARCH_UNAVAILABLE
        else -> null
    }
}
