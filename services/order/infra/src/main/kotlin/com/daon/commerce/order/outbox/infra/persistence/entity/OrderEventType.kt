package com.daon.commerce.order.outbox.infra.persistence.entity

import com.daon.commerce.order.outbox.domain.event.OrderEvent

enum class OrderEventType {
    ORDER_PAID,
    PAYMENT_FAILED,
    ORDER_PARTIALLY_CANCELED,
    ORDER_CANCELED,
    ORDER_EXPIRED,
    COUPON_COMPENSATED,
    ;

    companion object {
        fun of(event: OrderEvent): OrderEventType {
            return when (event) {
                is OrderEvent.Paid -> ORDER_PAID
                OrderEvent.PaymentFailed -> PAYMENT_FAILED
                is OrderEvent.PartiallyCanceled -> ORDER_PARTIALLY_CANCELED
                is OrderEvent.Canceled -> ORDER_CANCELED
                OrderEvent.Expired, OrderEvent.Superseded -> ORDER_EXPIRED
                is OrderEvent.CouponCompensated -> COUPON_COMPENSATED
            }
        }
    }
}
