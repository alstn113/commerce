package com.daon.commerce.order.payment.presentation.api.dto

data class DevConsistencyResponse(
    val orders: Map<String, Long>,
    val attempts: Map<String, Long>,
    val outboxPending: Long,
    val outboxFailed: Long,
    val stockMismatch: Long,
    val productStatusMismatch: Long,
    val paidWithoutApproval: Long,
    val fakePgConfirmCalls: Int,
)
