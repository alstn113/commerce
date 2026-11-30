package com.commerce.order.cancel.presentation.api

import com.commerce.order.cancel.application.CancelOrderService
import com.commerce.order.cancel.presentation.api.dto.CancelOrderRequest
import com.commerce.order.cancel.presentation.api.dto.RefundResponse
import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class CancelController(private val cancelOrderService: CancelOrderService) {
    @Operation(summary = "주문 취소(전체·부분)")
    @PostMapping("/api/v1/orders/{orderId}/cancel")
    fun cancel(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: CancelOrderRequest,
    ): ResponseEntity<RefundResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        val result = cancelOrderService(command)
        val response = RefundResponse(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
