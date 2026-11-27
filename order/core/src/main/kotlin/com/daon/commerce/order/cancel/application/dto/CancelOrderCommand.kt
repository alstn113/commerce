package com.daon.commerce.order.cancel.application.dto

import com.daon.commerce.order.common.domain.CancelFault

data class CancelOrderCommand(
    val orderId: Long,
    val userId: Long,
    val quantities: Map<Long, Int>?,
    val fault: CancelFault,
)
