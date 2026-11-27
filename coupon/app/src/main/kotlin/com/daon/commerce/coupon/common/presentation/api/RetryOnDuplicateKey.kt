package com.daon.commerce.coupon.common.presentation.api

import org.springframework.dao.DataIntegrityViolationException

fun <T> retryOnDuplicateKey(block: () -> T): T {
    try {
        return block()
    } catch (exception: DataIntegrityViolationException) {
        return block()
    }
}
