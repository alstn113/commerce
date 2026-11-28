package com.daon.commerce.display.common.presentation.api.exception

import com.daon.commerce.display.common.application.exception.BaseException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.InvalidExhibitionException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is InvalidExhibitionException -> ErrorType.INVALID_EXHIBITION
        is ExhibitionNotFoundException -> ErrorType.EXHIBITION_NOT_FOUND
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
