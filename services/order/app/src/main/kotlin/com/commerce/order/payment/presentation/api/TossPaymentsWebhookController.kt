package com.commerce.order.payment.presentation.api

import com.commerce.order.config.ApiOnly
import com.commerce.order.payment.application.HandlePaymentWebhookService
import com.commerce.order.payment.application.dto.HandlePaymentWebhookCommand
import com.commerce.order.payment.presentation.api.dto.TossPaymentsWebhookRequest
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class TossPaymentsWebhookController(private val handlePaymentWebhookService: HandlePaymentWebhookService) {
    @Operation(
        summary = "토스페이먼츠 웹훅 수신",
        description = "서명이 없으므로 본문을 믿지 않고 PG에 다시 조회해 반영합니다. 토큰 없이 부를 수 있습니다.",
    )
    @PostMapping("/api/v1/webhooks/toss")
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
