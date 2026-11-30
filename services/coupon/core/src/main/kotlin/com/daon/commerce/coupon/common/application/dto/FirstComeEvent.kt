package com.daon.commerce.coupon.common.application.dto

import java.time.Instant

data class FirstComeEvent(
    val templateId: Long,
    val maxIssueCount: Int,
    val until: Instant,
    val waitingRoom: Boolean = false,
)
