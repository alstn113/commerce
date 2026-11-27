package com.daon.commerce.catalog.common.application.exception

abstract class BaseException(
    message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
