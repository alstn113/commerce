package com.commerce.order.payment.presentation.api

import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.payment.application.AbandonPaymentService
import com.commerce.order.payment.application.ConfirmPaymentService
import com.commerce.order.payment.application.PreparePaymentService
import com.commerce.order.payment.application.dto.AbandonPaymentCommand
import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.presentation.api.dto.ConfirmPaymentRequest
import com.commerce.order.payment.presentation.api.dto.PaymentResponse
import com.commerce.order.payment.presentation.api.dto.PreparePaymentRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class PaymentController(
    private val preparePaymentService: PreparePaymentService,
    private val confirmPaymentService: ConfirmPaymentService,
    private val abandonPaymentService: AbandonPaymentService,
) {
    @Operation(
        summary = "결제 준비",
        description = "쿠폰을 예약하고 결제 시도(attemptId)를 만듭니다. 쿠폰을 거절하면 coupon이 준 4xx 상태와 code를 그대로 돌려줍니다.",
    )
    @ApiResponse(responseCode = "200", description = "준비했습니다. 본문의 attemptId와 amount로 PG 결제를 진행한 뒤 승인(confirm)을 요청합니다.")
    @ApiResponse(responseCode = "409", description = "주문이 이미 만료됐습니다(ORDER_EXPIRED).")
    @ApiResponse(responseCode = "422", description = "쿠폰 할인 뒤 결제 금액이 0원 이하입니다(AMOUNT_TOO_SMALL).")
    @ApiResponse(responseCode = "503", description = "쿠폰 서비스를 쓸 수 없습니다(COUPON_UNAVAILABLE).")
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

    @Operation(summary = "결제 승인")
    @ApiResponse(responseCode = "200", description = "승인했습니다(code가 PAID).")
    @ApiResponse(
        responseCode = "202",
        description = "PG의 승인 결과를 모르는 상태입니다(code가 PAYMENT_UNKNOWN). 실패로 보지 않고 쿠폰 예약과 재고를 " +
            "쥔 채 대사가 PG에 조회해 맞춥니다. 결과는 GET /api/v1/orders/{orderId}로 조회합니다. " +
            "승인이 확인되면 status가 PAID로 바뀌고 attempts의 해당 시도가 APPROVED가 됩니다.",
    )
    @ApiResponse(responseCode = "400", description = "요청한 amount가 준비한 시도의 금액과 다릅니다(AMOUNT_TAMPERED).")
    @ApiResponse(responseCode = "402", description = "카드사가 거절했습니다(CARD_DECLINED).")
    @ApiResponse(responseCode = "409", description = "시도가 승인할 수 있는 상태가 아니거나 주문이 만료됐습니다.")
    @ApiResponse(responseCode = "503", description = "PG를 쓸 수 없어 보내지 않았습니다(PG_UNAVAILABLE).")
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

    @Operation(summary = "결제 시도 포기")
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
