package com.daon.commerce.catalog.common.application.exception

class ProductSourceUnavailableException(
    message: String,
    cause: Throwable? = null,
) : BaseException(message, cause)
