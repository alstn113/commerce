package com.daon.commerce.order.payment.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.payment.application.HandlePaymentWebhookService
import com.daon.commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import com.daon.commerce.order.payment.presentation.api.dto.TossPaymentsWebhookRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class TossPaymentsWebhookController(private val handlePaymentWebhookService: HandlePaymentWebhookService) {
    @PostMapping("/webhooks/toss")
    fun tossWebhook(@RequestBody request: TossPaymentsWebhookRequest): ResponseEntity<Unit> {
        val attemptId = request.attemptId
        if (request.eventType == PAYMENT_STATUS_CHANGED && attemptId != null) {
            val command = HandlePaymentWebhookCommand(attemptId)
            handlePaymentWebhookService(command)
        }
        return ResponseEntity
            .ok()
            .build()
    }

    companion object {
        const val PAYMENT_STATUS_CHANGED = "PAYMENT_STATUS_CHANGED"
    }
}
