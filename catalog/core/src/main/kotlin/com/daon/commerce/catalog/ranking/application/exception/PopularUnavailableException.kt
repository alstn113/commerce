package com.daon.commerce.catalog.ranking.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

class PopularUnavailableException : BaseException("popular snapshot is missing or older than its serving limit")
