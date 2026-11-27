package commerce.coupon.issue.presentation.api

import commerce.coupon.common.presentation.api.retryOnDuplicateKey
import commerce.coupon.issue.application.CreateTemplateService
import commerce.coupon.issue.application.GetUserCouponsService
import commerce.coupon.issue.application.IssueCouponService
import commerce.coupon.issue.application.dto.UserCouponsQuery
import commerce.coupon.issue.presentation.api.dto.CreateTemplateRequest
import commerce.coupon.issue.presentation.api.dto.IssueCouponRequest
import commerce.coupon.issue.presentation.api.dto.IssuedCouponResponse
import commerce.coupon.issue.presentation.api.dto.TemplateResponse
import commerce.coupon.issue.presentation.api.dto.UserCouponResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class IssueController(
    private val createTemplateService: CreateTemplateService,
    private val issueCouponService: IssueCouponService,
    private val getUserCouponsService: GetUserCouponsService,
) {
    @PostMapping("/coupon-templates")
    fun createTemplate(@RequestBody request: CreateTemplateRequest): TemplateResponse {
        val templateId = createTemplateService(request.toCommand())
        return TemplateResponse(templateId)
    }

    @PostMapping("/coupon-templates/{templateId}/issue")
    fun issue(
        @PathVariable templateId: Long,
        @RequestBody request: IssueCouponRequest,
    ): IssuedCouponResponse {
        val command = request.toCommand(templateId)
        val result = retryOnDuplicateKey { issueCouponService(command) }
        return IssuedCouponResponse.from(result)
    }

    @GetMapping("/users/{userId}/coupons")
    fun coupons(@PathVariable userId: Long): List<UserCouponResponse> {
        val results = getUserCouponsService(UserCouponsQuery(userId))
        return results.map { result -> UserCouponResponse.from(result) }
    }
}
