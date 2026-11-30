package com.commerce.coupon.usage.presentation.api

import com.commerce.coupon.common.presentation.api.retryOnDuplicateKey
import com.commerce.coupon.config.ApiOnly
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
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class UsageController(
    private val reserveCouponService: ReserveCouponService,
    private val calculateDiscountsService: CalculateDiscountsService,
    private val findUsagesService: FindUsagesService,
) {
    @PostMapping("/internal/v1/coupons/{userCouponId}/reserve")
    fun reserve(
        @PathVariable userCouponId: Long,
        @RequestBody request: ReserveCouponRequest,
    ): ResponseEntity<UsageReply> {
        val command = request.toCommand(userCouponId)
        val result = retryOnDuplicateKey { reserveCouponService(command) }
        return respond(result)
    }

    @GetMapping("/internal/v1/coupons/discounts")
    fun calculateDiscounts(@Valid params: CalculateDiscountsParams): ResponseEntity<CalculatedDiscountsResponse> {
        val query = params.toQuery()
        val results = calculateDiscountsService(query)
        val response = CalculatedDiscountsResponse.from(results)
        return ResponseEntity
            .ok()
            .body(response)
    }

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
