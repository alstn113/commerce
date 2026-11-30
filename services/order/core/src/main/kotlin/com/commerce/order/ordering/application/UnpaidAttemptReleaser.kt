package com.commerce.order.ordering.application

interface UnpaidAttemptReleaser {
    fun releaseUnpaid(orderId: Long)
}
