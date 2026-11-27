package commerce.order.order.domain

enum class OrderStatus {
    PENDING,
    PAYING,
    PAID,
    HOLD,
    CANCELED,
    EXPIRED,
}
