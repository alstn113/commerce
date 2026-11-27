package commerce.order.cancel.presentation.api

import commerce.order.cancel.application.CancelOrderService
import commerce.order.cancel.presentation.api.dto.CancelOrderRequest
import commerce.order.cancel.presentation.api.dto.RefundResponse
import commerce.order.common.presentation.api.USER_HEADER
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
class CancelController(private val cancelOrderService: CancelOrderService) {
    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(
        @RequestHeader(USER_HEADER) userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: CancelOrderRequest,
    ): RefundResponse {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        return RefundResponse(cancelOrderService(command))
    }
}
