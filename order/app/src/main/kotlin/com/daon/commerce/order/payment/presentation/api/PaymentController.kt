package com.daon.commerce.order.payment.presentation.api

import com.daon.commerce.order.common.presentation.api.CurrentUserId
import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.payment.application.AbandonPaymentService
import com.daon.commerce.order.payment.application.ConfirmPaymentService
import com.daon.commerce.order.payment.application.PreparePaymentService
import com.daon.commerce.order.payment.application.dto.AbandonPaymentCommand
import com.daon.commerce.order.payment.application.dto.PayResult
import com.daon.commerce.order.payment.presentation.api.dto.ConfirmPaymentRequest
import com.daon.commerce.order.payment.presentation.api.dto.PaymentResponse
import com.daon.commerce.order.payment.presentation.api.dto.PreparePaymentRequest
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
    @PostMapping("/orders/{orderId}/payments/prepare")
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

    @PostMapping("/orders/{orderId}/payments/confirm")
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

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@CurrentUserId userId: Long, @PathVariable orderId: Long, @PathVariable attemptId: String) {
        val command = AbandonPaymentCommand(
            orderId = orderId,
            userId = userId,
            attemptId = attemptId,
        )
        abandonPaymentService(command)
    }

    private fun respond(result: PayResult): ResponseEntity<PaymentResponse> {
        val response = PaymentResponse.from(result)
        return ResponseEntity
            .status(response.status)
            .body(response)
    }
}
