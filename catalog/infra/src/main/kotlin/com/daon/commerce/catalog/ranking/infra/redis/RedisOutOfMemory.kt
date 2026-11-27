package com.daon.commerce.catalog.ranking.infra.redis

import org.springframework.dao.DataAccessException

fun DataAccessException.isOutOfMemory(): Boolean {
    return generateSequence<Throwable>(this) { throwable -> throwable.cause }
        .any { throwable -> throwable.message?.contains("OOM command not allowed") == true }
}
