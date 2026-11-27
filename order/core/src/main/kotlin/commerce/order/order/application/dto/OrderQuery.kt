package commerce.order.order.application.dto

data class OrderQuery(
    val orderId: Long,
    val userId: Long? = null,
)
