package com.commerce.catalog.search.application.exception

import com.commerce.catalog.common.application.exception.BaseException
import com.commerce.catalog.search.domain.FallbackReason

class ProductSearchUnavailableException(val reason: FallbackReason, cause: Throwable? = null) :
    BaseException("product search is unavailable: $reason", cause)
