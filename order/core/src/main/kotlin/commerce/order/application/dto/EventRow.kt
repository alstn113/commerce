package commerce.order.application.dto

data class EventRow(val id: Long, val orderId: Long, val payload: String, val attempts: Int)
