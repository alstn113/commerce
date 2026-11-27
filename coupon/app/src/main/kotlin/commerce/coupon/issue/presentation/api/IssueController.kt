package commerce.coupon.issue.presentation.api

import commerce.coupon.common.presentation.api.retryOnDuplicateKey
import commerce.coupon.issue.application.CreateTemplateService
import commerce.coupon.issue.application.GetUserCouponsService
import commerce.coupon.issue.application.IssueCouponService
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
    private val createTemplate: CreateTemplateService,
    private val issueCoupon: IssueCouponService,
    private val getUserCoupons: GetUserCouponsService,
) {
    @PostMapping("/coupon-templates")
    fun createTemplate(@RequestBody req: CreateTemplateRequest) = TemplateResponse(createTemplate(req.toCommand()))

    @PostMapping("/coupon-templates/{templateId}/issue")
    fun issue(@PathVariable templateId: Long, @RequestBody req: IssueCouponRequest) =
        IssuedCouponResponse.from(retryOnDuplicateKey { issueCoupon(templateId, req.userId) })

    @GetMapping("/users/{userId}/coupons")
    fun coupons(@PathVariable userId: Long) = getUserCoupons(userId).map { UserCouponResponse.from(it) }
}
