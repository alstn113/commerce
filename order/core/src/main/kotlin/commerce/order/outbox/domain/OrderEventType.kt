package commerce.order.outbox.domain

object OrderEventType {
    const val PAID = "ORDER_PAID"
    const val PAYMENT_FAILED = "PAYMENT_FAILED"
    const val PARTIALLY_CANCELED = "ORDER_PARTIALLY_CANCELED"
    const val CANCELED = "ORDER_CANCELED"
    const val EXPIRED = "ORDER_EXPIRED"
    const val COUPON_COMPENSATED = "COUPON_COMPENSATED"
}
