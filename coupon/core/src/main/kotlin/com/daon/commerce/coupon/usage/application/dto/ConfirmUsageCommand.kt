package com.daon.commerce.coupon.usage.application.dto

data class ConfirmUsageCommand(
    val usageId: String,
    val discountAmount: Long,
    val sequence: Int,
)
