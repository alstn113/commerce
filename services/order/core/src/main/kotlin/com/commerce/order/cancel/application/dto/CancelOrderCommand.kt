package com.commerce.order.cancel.application.dto

import com.commerce.order.common.domain.CancelFault

data class CancelOrderCommand(
    val orderId: Long,
    val userId: Long,
    val idempotencyKey: String,
    val quantities: Map<Long, Int>?,
    val fault: CancelFault,
)
