package commerce.coupon.issue.domain.service

import commerce.coupon.common.domain.CouponTemplate
import commerce.coupon.common.domain.DiscountPolicy
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CouponIssuePolicyTest :
    DescribeSpec({
        val discountPolicy = DiscountPolicy(type = "FIXED", value = 1_000, maxDiscount = null, minOrderAmount = 0)
        val template = CouponTemplate(id = 1, discountPolicy = discountPolicy, maxIssueCount = 2, validDays = 7)

        describe("일반 발급 판정") {
            it("한도 안이고 받은 적이 없으면 발급한다") {
                CouponIssuePolicy.decide(template = template, issueCount = 1, existingCouponId = null) shouldBe
                    CouponIssuePolicy.Decision.Issue
            }
            it("이미 받았으면 기존 쿠폰 ID로 거절한다") {
                CouponIssuePolicy.decide(template = template, issueCount = 0, existingCouponId = 9) shouldBe
                    CouponIssuePolicy.Decision.AlreadyIssued(9)
            }
            it("이미 받았으면 매진이어도 기존 쿠폰을 먼저 알려 준다") {
                CouponIssuePolicy.decide(template = template, issueCount = 2, existingCouponId = 9) shouldBe
                    CouponIssuePolicy.Decision.AlreadyIssued(9)
            }
            it("발급 수가 한도에 닿으면 매진이다") {
                CouponIssuePolicy.decide(template = template, issueCount = 2, existingCouponId = null) shouldBe
                    CouponIssuePolicy.Decision.SoldOut
            }
            it("선착순 템플릿은 동기 발급하지 않고 응모로 보낸다") {
                val firstComeTemplate = template.copy(firstCome = true)
                CouponIssuePolicy.decide(template = firstComeTemplate, issueCount = 0, existingCouponId = 9) shouldBe
                    CouponIssuePolicy.Decision.FirstComeOnly
            }
        }
    })
