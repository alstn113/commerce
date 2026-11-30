package com.commerce.coupon.usage.application.dto

data class LoggedCommand(val requestHash: String, val result: UsageCommandResult)
