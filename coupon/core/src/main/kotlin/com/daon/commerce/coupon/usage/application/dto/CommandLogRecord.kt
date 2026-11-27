package com.daon.commerce.coupon.usage.application.dto

data class CommandLogRecord(
    val sequence: Int,
    val command: String,
    val responseStatus: Int,
)
