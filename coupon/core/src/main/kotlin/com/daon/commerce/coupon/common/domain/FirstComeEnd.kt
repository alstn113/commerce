package com.daon.commerce.coupon.common.domain

import java.time.Duration
import java.time.Instant

fun firstComeEndOf(
    createdAt: Instant,
    validDays: Int,
): Instant {
    return createdAt.plus(Duration.ofDays(validDays + 1L))
}
