package commerce.coupon.common.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class DiscountPolicyTest : DescribeSpec({
    describe("할인액") {
        it("정액은 주문 금액을 넘지 않는다") { DiscountPolicy("FIXED", 5_000, null, 0).discountFor(3_000) shouldBe 3_000 }
        it("정률 100%여도 주문 금액을 넘지 않는다") { DiscountPolicy("RATE", 100, null, 0).discountFor(10_000) shouldBe 10_000 }
        it("정률은 내림하고 최대 할인에서 멈춘다") {
            DiscountPolicy("RATE", 10, null, 0).discountFor(12_345) shouldBe 1_234
            DiscountPolicy("RATE", 10, 5_000, 0).discountFor(100_000) shouldBe 5_000
        }
        it("최소 주문 금액은 이상이면 통과한다") {
            DiscountPolicy("FIXED", 1, null, 10_000).meetsMinimum(10_000) shouldBe true
            DiscountPolicy("FIXED", 1, null, 10_000).meetsMinimum(9_999) shouldBe false
        }
    }
    describe("잘못된 정책은 만들지 않는다") {
        it("정률 100% 초과") { shouldThrow<IllegalArgumentException> { DiscountPolicy("RATE", 150, null, 0) } }
        it("할인 0 이하") { shouldThrow<IllegalArgumentException> { DiscountPolicy("FIXED", 0, null, 0) } }
        it("모르는 종류") { shouldThrow<IllegalArgumentException> { DiscountPolicy("BOGO", 1, null, 0) } }
    }
})
