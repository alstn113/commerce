package commerce.order.cancel.presentation.api.dto

import commerce.order.cancel.application.dto.CancelOrderCommand
import commerce.order.common.domain.CancelFault

data class CancelOrderRequest(val quantities: Map<Long, Int>? = null) {
    fun toCommand(
        orderId: Long,
        userId: Long,
    ): CancelOrderCommand {
        return CancelOrderCommand(
            orderId = orderId,
            userId = userId,
            quantities = quantities,
            fault = CancelFault.CUSTOMER,
        )
    }
}
