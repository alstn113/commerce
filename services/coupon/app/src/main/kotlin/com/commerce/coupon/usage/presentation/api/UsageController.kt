package com.commerce.coupon.usage.presentation.api

import com.commerce.coupon.common.presentation.api.retryOnDuplicateKey
import com.commerce.coupon.config.ApiOnly
import com.commerce.coupon.config.OpenApiConfig
import com.commerce.coupon.usage.application.CalculateDiscountsService
import com.commerce.coupon.usage.application.FindUsagesService
import com.commerce.coupon.usage.application.ReserveCouponService
import com.commerce.coupon.usage.application.dto.UsageCommandResult
import com.commerce.coupon.usage.application.dto.UsageReply
import com.commerce.coupon.usage.presentation.api.dto.CalculateDiscountsParams
import com.commerce.coupon.usage.presentation.api.dto.CalculatedDiscountsResponse
import com.commerce.coupon.usage.presentation.api.dto.ReserveCouponRequest
import com.commerce.coupon.usage.presentation.api.dto.UsageSearchParams
import com.commerce.coupon.usage.presentation.api.dto.UsagesResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.SERVICE_TOKEN)
@ApiOnly
class UsageController(
    private val reserveCouponService: ReserveCouponService,
    private val calculateDiscountsService: CalculateDiscountsService,
    private val findUsagesService: FindUsagesService,
) {
    @Operation(summary = "쿠폰 사용 예약(order가 부름)")
    @PostMapping("/internal/v1/coupons/{userCouponId}/reserve")
    fun reserve(
        @PathVariable userCouponId: Long,
        @RequestBody request: ReserveCouponRequest,
    ): ResponseEntity<UsageReply> {
        val command = request.toCommand(userCouponId)
        val result = retryOnDuplicateKey { reserveCouponService(command) }
        return respond(result)
    }

    @Operation(
        summary = "주문 금액에 쓸 수 있는 쿠폰과 할인액 계산(order가 부름)",
        description = "예약과 같은 규칙(소유자·발급 상태·만료·최소 주문 금액·정률 상한)으로 계산하고 쿠폰은 바꾸지 않습니다. " +
            "할인액이 큰 쿠폰부터 돌려줍니다.",
    )
    @GetMapping("/internal/v1/coupons/discounts")
    fun calculateDiscounts(@Valid params: CalculateDiscountsParams): ResponseEntity<CalculatedDiscountsResponse> {
        val query = params.toQuery()
        val results = calculateDiscountsService(query)
        val response = CalculatedDiscountsResponse.from(results)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "쿠폰 사용 건 조회")
    @GetMapping("/internal/v1/usages")
    fun find(params: UsageSearchParams): ResponseEntity<UsagesResponse> {
        val query = params.toQuery()
        val results = findUsagesService(query)
        val response = UsagesResponse.from(results)
        return ResponseEntity
            .ok()
            .body(response)
    }

    private fun respond(result: UsageCommandResult): ResponseEntity<UsageReply> {
        val status = httpStatusOf(result.outcome)
        val response = UsageReply.from(result)
        return ResponseEntity
            .status(status)
            .body(response)
    }
}
