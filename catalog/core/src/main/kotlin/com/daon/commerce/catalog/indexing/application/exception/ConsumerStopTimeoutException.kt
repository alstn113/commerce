package com.daon.commerce.catalog.indexing.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

class ConsumerStopTimeoutException(
    message: String,
    cause: Throwable? = null,
) : BaseException(message, cause)
