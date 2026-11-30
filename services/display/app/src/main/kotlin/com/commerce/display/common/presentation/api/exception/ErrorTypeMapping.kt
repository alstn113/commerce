package com.commerce.display.common.presentation.api.exception

import com.commerce.display.common.application.exception.BaseException
import com.commerce.display.exhibition.application.exception.ExhibitionNotDeletableException
import com.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.commerce.display.exhibition.application.exception.ExhibitionNotPublishableException
import com.commerce.display.exhibition.application.exception.ExhibitionProductsUnavailableException
import com.commerce.display.exhibition.application.exception.ExhibitionStoreUnavailableException
import com.commerce.display.exhibition.application.exception.ExhibitionVersionConflictException
import com.commerce.display.exhibition.application.exception.InvalidExhibitionException
import com.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.commerce.display.viewing.application.exception.ProductSourceUnavailableException
import com.commerce.display.viewing.application.exception.SnapshotTooLargeException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is InvalidExhibitionException -> ErrorType.INVALID_EXHIBITION
        is ExhibitionNotFoundException -> ErrorType.EXHIBITION_NOT_FOUND
        is ExhibitionVersionConflictException -> ErrorType.EXHIBITION_VERSION_CONFLICT
        is ExhibitionNotPublishableException -> ErrorType.EXHIBITION_NOT_PUBLISHABLE
        is ExhibitionNotDeletableException -> ErrorType.EXHIBITION_NOT_DELETABLE
        is ExhibitionProductsUnavailableException -> ErrorType.EXHIBITION_PRODUCTS_UNAVAILABLE
        is ExhibitionStoreUnavailableException -> ErrorType.EXHIBITION_STORE_UNAVAILABLE
        is ExhibitionUnavailableException -> ErrorType.EXHIBITION_UNAVAILABLE
        is ProductSourceUnavailableException -> ErrorType.EXHIBITION_PRODUCTS_UNAVAILABLE
        is SnapshotTooLargeException -> ErrorType.INTERNAL_SERVER_ERROR
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
