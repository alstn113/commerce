package commerce.coupon.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

/** 51 §3·§4-4의 표를 DB 없이 그대로 확인합니다. */
class UsageRulesTest : DescribeSpec({
    val cancelAt = Instant.parse("2026-11-26T14:59:00Z")
    fun usage(s: UsageStatus, discount: Long? = 3_000) = CouponUsage("a_1", "a", 1, s, discount)

    describe("confirm") {
        it("예약 상태에서 같은 할인액이면 확정한다") { UsageRules.confirm(usage(UsageStatus.RESERVED), 3_000) shouldBe UsageRules.Confirm.CONFIRM }
        it("예약 때와 할인액이 다르면 금액 불일치로 거절한다") { UsageRules.confirm(usage(UsageStatus.RESERVED), 2_999) shouldBe UsageRules.Confirm.REJECT_AMOUNT }
        it("예약이 아니면 예약 없음으로 답한다") {
            UsageStatus.values().filter { it != UsageStatus.RESERVED }.forEach { UsageRules.confirm(usage(it), 3_000) shouldBe UsageRules.Confirm.NO_RESERVATION }
        }
    }

    describe("release") {
        it("예약·확정 거절 상태는 해제한다") {
            listOf(UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED).forEach { UsageRules.release(usage(it)) shouldBe UsageRules.Release.RELEASE }
        }
        it("확정된 건은 해제가 아니라 복원 대상이라 거절한다") { UsageRules.release(usage(UsageStatus.CONFIRMED)) shouldBe UsageRules.Release.ALREADY_CONFIRMED }
        it("끝난 건은 거절한다") { UsageStatus.values().filter { it.closed }.forEach { UsageRules.release(usage(it)) shouldBe UsageRules.Release.CLOSED } }
    }

    describe("restore") {
        it("확정 결과가 아직 없으면 나중에 다시 보내라고 한다(425)") {
            UsageRules.restore(usage(UsageStatus.RESERVED), { error("쿠폰을 읽지 않아야 함") }, cancelAt, "CUSTOMER") shouldBe UsageRules.Restore.TOO_EARLY
        }
        it("확정이 거절됐던 건은 만료·귀책을 보지 않고 해제로 끝낸다") {
            UsageRules.restore(usage(UsageStatus.CONFIRM_REJECTED), { error("쿠폰을 읽지 않아야 함") }, cancelAt, "SELLER") shouldBe UsageRules.Restore.RELEASE
        }
        it("취소 완료 시각에 유효했으면 도착이 늦어도 복원한다") {
            UsageRules.restore(usage(UsageStatus.CONFIRMED), { cancelAt.plusSeconds(60) }, cancelAt, "CUSTOMER") shouldBe UsageRules.Restore.RESTORE
        }
        it("취소 완료 시각에 이미 만료면 고객 귀책은 복원하지 않고 판매자 귀책은 보상한다") {
            UsageRules.restore(usage(UsageStatus.CONFIRMED), { cancelAt }, cancelAt, "CUSTOMER") shouldBe UsageRules.Restore.NOT_RESTORE
            UsageRules.restore(usage(UsageStatus.CONFIRMED), { cancelAt }, cancelAt, "SELLER") shouldBe UsageRules.Restore.COMPENSATE
        }
    }

    describe("usageId") {
        it("규칙대로 쓴 ID만 푼다") {
            parseUsageId("a-b_12") shouldBe ("a-b" to 12L)
            parseUsageId("a_012") shouldBe null
            parseUsageId("a_x") shouldBe null
        }
    }
})

class DiscountPolicyTest : DescribeSpec({
    describe("할인액") {
        it("정액은 주문 금액을 넘지 않는다") { DiscountPolicy("FIXED", 3_000, null, 0).discountFor(2_000) shouldBe 2_000 }
        it("정률은 내림하고 최대 할인에서 멈춘다") {
            DiscountPolicy("RATE", 10, null, 0).discountFor(12_345) shouldBe 1_234
            DiscountPolicy("RATE", 10, 5_000, 0).discountFor(100_000) shouldBe 5_000
        }
        it("최소 주문 금액은 이상이면 통과한다") {
            DiscountPolicy("FIXED", 1, null, 10_000).meetsMinimum(10_000) shouldBe true
            DiscountPolicy("FIXED", 1, null, 10_000).meetsMinimum(9_999) shouldBe false
        }
    }
})
