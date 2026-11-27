package com.daon.commerce.coupon.common.application.exception

abstract class BaseException(
    message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
