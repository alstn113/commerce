package com.daon.commerce.order.order.application.port

interface UnpaidAttemptReleasePort {
    fun releaseUnpaid(orderId: Long)
}
