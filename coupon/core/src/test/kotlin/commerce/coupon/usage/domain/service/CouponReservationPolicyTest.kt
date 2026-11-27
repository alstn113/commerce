package commerce.coupon.usage.domain.service

import commerce.coupon.common.domain.DiscountPolicy
import commerce.coupon.common.domain.UserCouponStatus
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CouponReservationPolicyTest :
    DescribeSpec({
        val discountPolicy = DiscountPolicy(type = "RATE", value = 10, maxDiscount = 5_000, minOrderAmount = 10_000)

        describe("예약 판정") {
            it("주인이 최소 금액 이상으로 예약하면 최종 금액으로 할인액을 고정한다") {
                CouponReservationPolicy.decide(
                    ownerUserId = 1,
                    requesterUserId = 1,
                    discountPolicy = discountPolicy,
                    finalOrderAmount = 20_000,
                ) shouldBe CouponReservationPolicy.Decision.Reserve(2_000)
            }
            it("쿠폰이 없으면 찾을 수 없다고 답한다") {
                CouponReservationPolicy.decide(
                    ownerUserId = null,
                    requesterUserId = 1,
                    discountPolicy = null,
                    finalOrderAmount = 20_000,
                ) shouldBe CouponReservationPolicy.Decision.CouponNotFound
            }
            it("남의 쿠폰은 없는 쿠폰처럼 답한다") {
                CouponReservationPolicy.decide(
                    ownerUserId = 2,
                    requesterUserId = 1,
                    discountPolicy = discountPolicy,
                    finalOrderAmount = 20_000,
                ) shouldBe CouponReservationPolicy.Decision.CouponNotFound
            }
            it("최종 금액이 최소 주문 금액보다 작으면 거절한다") {
                CouponReservationPolicy.decide(
                    ownerUserId = 1,
                    requesterUserId = 1,
                    discountPolicy = discountPolicy,
                    finalOrderAmount = 9_999,
                ) shouldBe CouponReservationPolicy.Decision.MinimumNotMet
            }
        }

        describe("예약 경합에서 진 이유") {
            it("쿠폰이 발급 상태로 남아 있으면 만료 때문이다") {
                CouponReservationPolicy.lossReason(UserCouponStatus.ISSUED) shouldBe
                    CouponReservationPolicy.Loss.EXPIRED
            }
            it("다른 시도가 쥐었거나 썼으면 점유 때문이다") {
                listOf(UserCouponStatus.RESERVED, UserCouponStatus.USED).forEach { status ->
                    CouponReservationPolicy.lossReason(status) shouldBe CouponReservationPolicy.Loss.HELD
                }
            }
        }
    })
