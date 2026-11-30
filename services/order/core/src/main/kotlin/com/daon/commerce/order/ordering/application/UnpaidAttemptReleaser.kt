package com.daon.commerce.order.ordering.application

interface UnpaidAttemptReleaser {
    fun releaseUnpaid(orderId: Long)
}
