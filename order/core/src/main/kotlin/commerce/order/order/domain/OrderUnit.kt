package commerce.order.order.domain

/** 주문 수량 하나(= order_units 한 행). paid는 할인 안분 뒤 실결제액이라 부분 취소는 이만큼만 환불합니다. */
data class OrderUnit(val id: Long, val itemId: Long, val productId: Long, val price: Long, val paid: Long)
