package com.daon.commerce.catalog.common.presentation.api.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
