package com.daon.commerce.coupon.common.domain

import java.time.Instant

enum class UserCouponStatus { ISSUED, RESERVED, USED }

fun displayStatus(
    status: UserCouponStatus,
    expiresAt: Instant,
    now: Instant,
): String {
    if (status == UserCouponStatus.ISSUED && !expiresAt.isAfter(now)) {
        return "EXPIRED"
    }
    return status.name
}
