package commerce.order.payment.presentation.api

import commerce.order.payment.application.HandlePaymentWebhookService
import commerce.order.payment.presentation.api.dto.TossWebhookRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** 토스 웹훅. 10초 안에 200을 줘야 재전송이 멈춥니다(최대 7회). 처리는 조회로 재확인하는 짧은 일만. */
@RestController
class TossWebhookController(private val handleWebhook: HandlePaymentWebhookService) {
    @PostMapping("/webhooks/toss")
    fun tossWebhook(@RequestBody body: TossWebhookRequest): ResponseEntity<kotlin.Unit> {
        val orderId = body.data?.orderId
        if (body.eventType == "PAYMENT_STATUS_CHANGED" && orderId != null) handleWebhook(orderId)
        return ResponseEntity.ok().build()
    }
}
