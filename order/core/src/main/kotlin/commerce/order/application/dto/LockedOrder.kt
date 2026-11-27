package commerce.order.application.dto

import commerce.order.domain.OrderStatus
import java.time.Instant

data class LockedOrder(val id: Long, val userId: Long, val status: OrderStatus, val total: Long, val payDeadline: Instant)
