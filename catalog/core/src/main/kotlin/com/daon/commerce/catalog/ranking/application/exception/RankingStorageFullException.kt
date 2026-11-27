package com.daon.commerce.catalog.ranking.application.exception

import com.daon.commerce.catalog.common.application.exception.BaseException

class RankingStorageFullException(cause: Throwable) : BaseException("ranking redis is out of memory", cause)
