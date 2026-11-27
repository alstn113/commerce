package com.daon.commerce.catalog.search.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

class SearchUnavailableException(
    message: String,
    cause: Throwable? = null,
) : BaseException(message, cause)
