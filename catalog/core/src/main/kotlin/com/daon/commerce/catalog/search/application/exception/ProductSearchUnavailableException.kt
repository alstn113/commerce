package com.daon.commerce.catalog.search.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException
import com.daon.commerce.catalog.search.domain.FallbackReason

class ProductSearchUnavailableException(
    val reason: FallbackReason,
    cause: Throwable? = null,
) : BaseException("product search is unavailable: $reason", cause)
