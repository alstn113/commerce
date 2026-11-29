package com.daon.commerce.coupon.usage.presentation.api

import com.daon.commerce.coupon.common.presentation.api.retryOnDuplicateKey
import com.daon.commerce.coupon.config.ApiOnly
import com.daon.commerce.coupon.usage.application.ConfirmUsageService
import com.daon.commerce.coupon.usage.application.FindUsagesService
import com.daon.commerce.coupon.usage.application.ReleaseUsageService
import com.daon.commerce.coupon.usage.application.ReserveCouponService
import com.daon.commerce.coupon.usage.application.RestoreUsageService
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageReply
import com.daon.commerce.coupon.usage.presentation.api.dto.ConfirmUsageRequest
import com.daon.commerce.coupon.usage.presentation.api.dto.ReleaseUsageRequest
import com.daon.commerce.coupon.usage.presentation.api.dto.ReserveCouponRequest
import com.daon.commerce.coupon.usage.presentation.api.dto.RestoreUsageRequest
import com.daon.commerce.coupon.usage.presentation.api.dto.UsageSearchParams
import com.daon.commerce.coupon.usage.presentation.api.dto.UsagesResponse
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
    private val confirmUsageService: ConfirmUsageService,
    private val releaseUsageService: ReleaseUsageService,
    private val restoreUsageService: RestoreUsageService,
    private val findUsagesService: FindUsagesService,
) {
    @PostMapping("/internal/coupons/{userCouponId}/reserve")
    fun reserve(
        @PathVariable userCouponId: Long,
        @RequestBody request: ReserveCouponRequest,
    ): ResponseEntity<UsageReply> {
        val command = request.toCommand(userCouponId)
        val result = retryOnDuplicateKey { reserveCouponService(command) }
        return respond(result)
    }

    @PostMapping("/internal/usages/{usageId}/confirm")
    fun confirm(@PathVariable usageId: String, @RequestBody request: ConfirmUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = confirmUsageService(command)
        return respond(result)
    }

    @PostMapping("/internal/usages/{usageId}/release")
    fun release(@PathVariable usageId: String, @RequestBody request: ReleaseUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = retryOnDuplicateKey { releaseUsageService(command) }
        return respond(result)
    }

    @PostMapping("/internal/usages/{usageId}/restore")
    fun restore(@PathVariable usageId: String, @RequestBody request: RestoreUsageRequest): ResponseEntity<UsageReply> {
        val command = request.toCommand(usageId)
        val result = restoreUsageService(command)
        return respond(result)
    }

    @GetMapping("/internal/usages")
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
