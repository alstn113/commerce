package commerce.order.payment.presentation.api

import commerce.order.common.presentation.api.USER_HEADER
import commerce.order.payment.application.AbandonPaymentService
import commerce.order.payment.application.ConfirmPaymentService
import commerce.order.payment.application.PreparePaymentService
import commerce.order.payment.application.dto.AbandonPaymentCommand
import commerce.order.payment.application.dto.PayResult
import commerce.order.payment.presentation.api.dto.ConfirmPaymentRequest
import commerce.order.payment.presentation.api.dto.PaymentResponse
import commerce.order.payment.presentation.api.dto.PreparePaymentRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
class PaymentController(
    private val preparePaymentService: PreparePaymentService,
    private val confirmPaymentService: ConfirmPaymentService,
    private val abandonPaymentService: AbandonPaymentService,
) {
    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(
        @RequestHeader(USER_HEADER) userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: PreparePaymentRequest,
    ): ResponseEntity<PaymentResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        return respond(preparePaymentService(command))
    }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(
        @RequestHeader(USER_HEADER) userId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: ConfirmPaymentRequest,
    ): ResponseEntity<PaymentResponse> {
        val command = request.toCommand(
            orderId = orderId,
            userId = userId,
        )
        return respond(confirmPaymentService(command))
    }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(
        @RequestHeader(USER_HEADER) userId: Long,
        @PathVariable orderId: Long,
        @PathVariable attemptId: String,
    ) {
        abandonPaymentService(
            AbandonPaymentCommand(
                orderId = orderId,
                userId = userId,
                attemptId = attemptId,
            ),
        )
    }

    private fun respond(result: PayResult): ResponseEntity<PaymentResponse> {
        val response = PaymentResponse.from(result)
        return ResponseEntity.status(response.status).body(response)
    }
}
