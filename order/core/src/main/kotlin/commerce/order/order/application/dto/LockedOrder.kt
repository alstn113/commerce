package commerce.order.order.application.dto

import commerce.order.order.domain.OrderStatus
import java.time.Instant

data class LockedOrder(val id: Long, val userId: Long, val status: OrderStatus, val total: Long, val payDeadline: Instant)
