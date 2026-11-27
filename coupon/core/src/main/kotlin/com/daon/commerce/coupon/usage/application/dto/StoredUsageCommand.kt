package com.daon.commerce.coupon.usage.application.dto

data class StoredUsageCommand(
    val requestHash: String,
    val result: UsageCommandResult,
)
