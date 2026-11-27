package commerce.order.order.application.port

interface UnpaidAttemptReleasePort {
    fun releaseUnpaid(orderId: Long)
}
