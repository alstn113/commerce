package com.commerce.order.outbox.infra.coupon

class CouponUnavailableException(cause: Throwable? = null) : RuntimeException("coupon service unavailable", cause)
