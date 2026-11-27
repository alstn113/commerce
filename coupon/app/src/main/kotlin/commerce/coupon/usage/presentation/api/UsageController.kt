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
import commerce.coupon.usage.presentation.api.dto.UsagesResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class UsageController(
    private val reserveCoupon: ReserveCouponService,
    private val confirmUsage: ConfirmUsageService,
    private val releaseUsage: ReleaseUsageService,
    private val restoreUsage: RestoreUsageService,
    private val findUsages: FindUsagesService,
) {
    // ---- 내부 API (주문 서비스 → 쿠폰 서비스), 51 §3 ----

    @PostMapping("/internal/coupons/{userCouponId}/reserve")
    fun reserve(@PathVariable userCouponId: Long, @RequestBody req: ReserveCouponRequest) = respond { reserveCoupon(userCouponId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/confirm")
    fun confirm(@PathVariable usageId: String, @RequestBody req: ConfirmUsageRequest) = respond { confirmUsage(usageId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/release")
    fun release(@PathVariable usageId: String, @RequestBody req: ReleaseUsageRequest) = respond { releaseUsage(usageId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/restore")
    fun restore(@PathVariable usageId: String, @RequestBody req: RestoreUsageRequest) = respond { restoreUsage(usageId, req.toCommand()) }

    @GetMapping("/internal/usages")
    fun find(@RequestParam(required = false) usageId: String?, @RequestParam(required = false) paymentAttemptId: String?) =
        UsagesResponse.from(retryOnDuplicateKey { findUsages(usageId, paymentAttemptId) })

    private fun respond(block: () -> UsageCommandResult): ResponseEntity<UsageCommandResponse> {
        val result = retryOnDuplicateKey(block)
        return ResponseEntity.status(httpStatusOf(result.outcome)).body(UsageCommandResponse.from(result))
    }
}
