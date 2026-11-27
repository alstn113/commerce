package com.daon.commerce.coupon.usage.infra.persistence.entity

import java.io.Serializable

data class CouponUsageCommandId(
    val usageId: String = "",
    val sequence: Int = 0,
) : Serializable
