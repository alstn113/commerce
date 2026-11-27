package commerce.order.cancel.application.dto

import commerce.order.cancel.domain.CancelFault

data class CancelOrderCommand(
    val orderId: Long,
    val userId: Long,
    val quantities: Map<Long, Int>?,
    val fault: CancelFault,
)
