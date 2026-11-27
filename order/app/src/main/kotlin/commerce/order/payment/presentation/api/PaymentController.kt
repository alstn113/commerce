package commerce.order.payment.presentation.api

import commerce.order.common.presentation.api.USER_HEADER
import commerce.order.payment.application.AbandonPaymentService
import commerce.order.payment.application.ConfirmPaymentService
import commerce.order.payment.application.PreparePaymentService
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
    private val preparePayment: PreparePaymentService,
    private val confirmPayment: ConfirmPaymentService,
    private val abandonPayment: AbandonPaymentService,
) {
    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: PreparePaymentRequest) =
        preparePayment(orderId, userId, r.userCouponId).let { ResponseEntity.status(it.status).body(PaymentResponse.from(it)) }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: ConfirmPaymentRequest) =
        confirmPayment(orderId, userId, r.paymentAttemptId, r.paymentKey, r.amount).let { ResponseEntity.status(it.status).body(PaymentResponse.from(it)) }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @PathVariable attemptId: String) = abandonPayment(orderId, userId, attemptId)
}
