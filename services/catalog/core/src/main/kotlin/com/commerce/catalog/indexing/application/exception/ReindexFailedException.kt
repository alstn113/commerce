package com.commerce.catalog.indexing.application.exception

import com.commerce.catalog.common.application.exception.BaseException

class ReindexFailedException(message: String, cause: Throwable? = null) : BaseException(message, cause)
