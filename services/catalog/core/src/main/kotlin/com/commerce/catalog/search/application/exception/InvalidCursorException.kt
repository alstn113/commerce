package com.commerce.catalog.search.application.exception

import com.commerce.catalog.common.application.exception.BaseException

class InvalidCursorException(message: String, cause: Throwable? = null) : BaseException(message, cause)
