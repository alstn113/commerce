package com.daon.commerce.order.ordering.application.port

interface UnpaidAttemptReleasePort {
    fun releaseUnpaid(orderId: Long)
}
