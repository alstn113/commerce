package com.daon.commerce.catalog.common.presentation.api.exception

import org.springframework.http.HttpStatus

enum class ErrorType(
    val status: HttpStatus,
    val code: String,
) {
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "BAD_REQUEST"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED"),
    INVALID_CURSOR(HttpStatus.BAD_REQUEST, "INVALID_CURSOR"),
    POPULAR_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "POPULAR_UNAVAILABLE"),
    SEARCH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_UNAVAILABLE"),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR"),
}
