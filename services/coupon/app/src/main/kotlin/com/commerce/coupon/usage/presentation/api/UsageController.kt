package com.commerce.coupon.usage.presentation.api

import com.commerce.coupon.common.presentation.api.retryOnDuplicateKey
import com.commerce.coupon.config.ApiOnly
import com.commerce.coupon.config.OpenApiConfig
import com.commerce.coupon.usage.application.ConfirmUsageService
import com.commerce.coupon.usage.application.FindUsagesService
import com.commerce.coupon.usage.application.ReleaseUsageService
import com.commerce.coupon.usage.application.ReserveCouponService
import com.commerce.coupon.usage.application.RestoreUsageService
import com.commerce.coupon.usage.application.dto.UsageCommandResult
import com.commerce.coupon.usage.application.dto.UsageReply
import com.commerce.coupon.usage.presentation.api.dto.ConfirmUsageRequest
import com.commerce.coupon.usage.presentation.api.dto.ReleaseUsageRequest
import com.commerce.coupon.usage.presentation.api.dto.ReserveCouponRequest
import com.commerce.coupon.usage.presentation.api.dto.RestoreUsageRequest
import com.commerce.coupon.usage.presentation.api.dto.UsageSearchParams
import com.commerce.coupon.usage.presentation.api.dto.UsagesResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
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
    private val confirmUsageService: ConfirmUsageService,
    private val releaseUsageService: ReleaseUsageService,
    private val restoreUsageService: RestoreUsageService,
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

    @Operation(summary = "쿠폰 사용 확정(Kafka 명령 전환 전 경로)")
    @PostMapping("/internal/v1/usages/{usageId}/confirm")
    fun confirm(@PathVariable usageId: String, @RequestBody request: ConfirmUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = confirmUsageService(command)
        return respond(result)
    }

    @Operation(summary = "쿠폰 예약 해제(Kafka 명령 전환 전 경로)")
    @PostMapping("/internal/v1/usages/{usageId}/release")
    fun release(@PathVariable usageId: String, @RequestBody request: ReleaseUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = retryOnDuplicateKey { releaseUsageService(command) }
        return respond(result)
    }

    @Operation(summary = "쿠폰 복원(Kafka 명령 전환 전 경로)")
    @PostMapping("/internal/v1/usages/{usageId}/restore")
    fun restore(@PathVariable usageId: String, @RequestBody request: RestoreUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = restoreUsageService(command)
        return respond(result)
    }

    @Operation(summary = "쿠폰 사용 건 조회")
    @GetMapping("/internal/v1/usages")
    fun find(params: UsageSearchParams): UsagesResponse {
        val query = params.toQuery()
        val results = findUsagesService(query)
        return UsagesResponse.from(results)
    }

    private fun respond(result: UsageCommandResult): ResponseEntity<UsageReply> {
        val status = httpStatusOf(result.outcome)
        val response = UsageReply.from(result)
        return ResponseEntity
            .status(status)
            .body(response)
    }
}
