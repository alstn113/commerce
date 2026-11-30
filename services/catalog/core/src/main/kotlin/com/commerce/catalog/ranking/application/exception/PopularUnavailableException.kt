package com.commerce.catalog.ranking.application.exception

import com.commerce.catalog.common.application.exception.BaseException

class PopularUnavailableException : BaseException("popular snapshot is missing or older than its serving limit")
