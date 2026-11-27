package com.daon.commerce.catalog.common.presentation.api.exception

import com.daon.commerce.catalog.common.application.exception.BaseException
import com.daon.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.catalog.ranking.application.exception.RankingStorageFullException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is PopularUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is OrderUnavailableException -> ErrorType.POPULAR_UNAVAILABLE
        is InvalidOrderSaleException -> ErrorType.INTERNAL_SERVER_ERROR
        is RankingStorageFullException -> ErrorType.INTERNAL_SERVER_ERROR
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
