package com.commerce.order.payment.presentation.api

import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.payment.application.AbandonPaymentService
import com.commerce.order.payment.application.ConfirmPaymentService
import com.commerce.order.payment.application.PreparePaymentService
import com.commerce.order.payment.application.dto.AbandonPaymentCommand
import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.presentation.api.dto.ConfirmPaymentRequest
import com.commerce.order.payment.presentation.api.dto.PaymentResponse
import com.commerce.order.payment.presentation.api.dto.PreparePaymentRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class PaymentController(
    private val preparePaymentService: PreparePaymentService,
    private val confirmPaymentService: ConfirmPaymentService,
    private val abandonPaymentService: AbandonPaymentService,
) {
    @PostMapping("/api/v1/orders/{orderId}/payments/prepare")
    fun prepare(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: PreparePaymentRequest,
    ): ResponseEntity<PaymentResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        val result = preparePaymentService(command)
        return respond(result)
    }

    @PostMapping("/api/v1/orders/{orderId}/payments/confirm")
    fun confirm(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: ConfirmPaymentRequest,
    ): ResponseEntity<PaymentResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        val result = confirmPaymentService(command)
        return respond(result)
    }

    @PostMapping("/api/v1/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(
        @CurrentUserId userId: Long,
        @PathVariable orderId: Long,
        @PathVariable attemptId: String,
    ): ResponseEntity<Void> {
        val command = AbandonPaymentCommand(
            orderId = orderId,
            userId = userId,
            attemptId = attemptId,
        )
        abandonPaymentService(command)
        return ResponseEntity
            .ok()
            .build()
    }

    private fun respond(result: PayResult): ResponseEntity<PaymentResponse> {
        val response = PaymentResponse.from(result)
        return ResponseEntity
            .status(response.status)
            .body(response)
    }
}
