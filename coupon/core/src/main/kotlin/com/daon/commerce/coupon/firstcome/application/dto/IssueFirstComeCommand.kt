package com.daon.commerce.coupon.firstcome.application.dto

import java.time.Instant

data class IssueFirstComeCommand(
    val templateId: Long,
    val userId: Long,
    val requestedAt: Instant,
)
