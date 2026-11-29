package com.daon.commerce.order.cancel.presentation.api

import com.daon.commerce.order.cancel.application.CancelOrderService
import com.daon.commerce.order.cancel.presentation.api.dto.CancelOrderRequest
import com.daon.commerce.order.cancel.presentation.api.dto.RefundResponse
import com.daon.commerce.order.common.presentation.api.CurrentUserId
import com.daon.commerce.order.config.ApiOnly
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class CancelController(private val cancelOrderService: CancelOrderService) {
    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: CancelOrderRequest,
    ): RefundResponse {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        val result = cancelOrderService(command)
        return RefundResponse(result)
    }
}
