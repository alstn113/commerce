package com.commerce.order.cancel.presentation.api

import com.commerce.order.cancel.application.CancelOrderService
import com.commerce.order.cancel.presentation.api.dto.CancelOrderRequest
import com.commerce.order.cancel.presentation.api.dto.RefundResponse
import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import jakarta.validation.Valid
import jakarta.validation.constraints.Size
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class CancelController(private val cancelOrderService: CancelOrderService) {
    @PostMapping("/api/v1/orders/{orderId}/cancel")
    fun cancel(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @RequestHeader("Idempotency-Key") @Size(min = 1, max = 64) idempotencyKey: String,
        @Valid @RequestBody request: CancelOrderRequest,
    ): ResponseEntity<RefundResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
            idempotencyKey = idempotencyKey,
        )
        val result = cancelOrderService(command)
        val response = RefundResponse(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
