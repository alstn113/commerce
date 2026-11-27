package com.daon.commerce.catalog.ranking.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

class OrderUnavailableException(
    message: String,
    cause: Throwable? = null,
) : BaseException(message, cause)
