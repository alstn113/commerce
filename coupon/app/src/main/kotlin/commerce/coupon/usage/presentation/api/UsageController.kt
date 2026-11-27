package commerce.coupon.usage.presentation.api

import commerce.coupon.common.presentation.api.retryOnDuplicateKey
import commerce.coupon.usage.application.ConfirmUsageService
import commerce.coupon.usage.application.FindUsagesService
import commerce.coupon.usage.application.ReleaseUsageService
import commerce.coupon.usage.application.ReserveCouponService
import commerce.coupon.usage.application.RestoreUsageService
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.presentation.api.dto.ConfirmUsageRequest
import commerce.coupon.usage.presentation.api.dto.ReleaseUsageRequest
import commerce.coupon.usage.presentation.api.dto.ReserveCouponRequest
import commerce.coupon.usage.presentation.api.dto.RestoreUsageRequest
import commerce.coupon.usage.presentation.api.dto.UsageCommandResponse
import commerce.coupon.usage.presentation.api.dto.UsageSearchParams
import commerce.coupon.usage.presentation.api.dto.UsagesResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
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
    ): ResponseEntity<UsageCommandResponse> {
        val command = request.toCommand(userCouponId)
        return respond { reserveCouponService(command) }
    }

    @PostMapping("/internal/usages/{usageId}/confirm")
    fun confirm(
        @PathVariable usageId: String,
        @RequestBody request: ConfirmUsageRequest,
    ): ResponseEntity<UsageCommandResponse> {
        val command = request.toCommand(usageId)
        return respond { confirmUsageService(command) }
    }

    @PostMapping("/internal/usages/{usageId}/release")
    fun release(
        @PathVariable usageId: String,
        @RequestBody request: ReleaseUsageRequest,
    ): ResponseEntity<UsageCommandResponse> {
        val command = request.toCommand(usageId)
        return respond { releaseUsageService(command) }
    }

    @PostMapping("/internal/usages/{usageId}/restore")
    fun restore(
        @PathVariable usageId: String,
        @RequestBody request: RestoreUsageRequest,
    ): ResponseEntity<UsageCommandResponse> {
        val command = request.toCommand(usageId)
        return respond { restoreUsageService(command) }
    }

    @GetMapping("/internal/usages")
    fun find(params: UsageSearchParams): UsagesResponse {
        val query = params.toQuery()
        val results = retryOnDuplicateKey { findUsagesService(query) }
        return UsagesResponse.from(results)
    }

    private fun respond(block: () -> UsageCommandResult): ResponseEntity<UsageCommandResponse> {
        val result = retryOnDuplicateKey(block)
        return ResponseEntity.status(httpStatusOf(result.outcome)).body(UsageCommandResponse.from(result))
    }
}
