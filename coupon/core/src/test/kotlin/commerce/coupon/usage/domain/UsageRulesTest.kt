package commerce.coupon.usage.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class UsageRulesTest :
    DescribeSpec({
        val cancelAt = Instant.parse("2026-11-26T14:59:00Z")

        fun usageOf(
            status: UsageStatus,
            discount: Long? = 3_000,
        ): CouponUsage {
            return CouponUsage(usageId = "a_1", attemptId = "a", userCouponId = 1, status = status, discount = discount)
        }

        fun couponNotRead(): Instant {
            error("쿠폰을 읽지 않아야 함")
        }

        describe("confirm") {
            it("예약 상태에서 같은 할인액이면 확정한다") {
                UsageRules.confirm(usage = usageOf(UsageStatus.RESERVED), requestedDiscount = 3_000) shouldBe
                    UsageRules.Confirm.CONFIRM
            }
            it("예약 때와 할인액이 다르면 금액 불일치로 거절한다") {
                UsageRules.confirm(usage = usageOf(UsageStatus.RESERVED), requestedDiscount = 2_999) shouldBe
                    UsageRules.Confirm.REJECT_AMOUNT
            }
            it("예약이 아니면 예약 없음으로 답한다") {
                UsageStatus.entries.filter { status -> status != UsageStatus.RESERVED }.forEach { status ->
                    UsageRules.confirm(usage = usageOf(status), requestedDiscount = 3_000) shouldBe
                        UsageRules.Confirm.NO_RESERVATION
                }
            }
        }

        describe("release") {
            it("예약·확정 거절 상태는 해제한다") {
                listOf(UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED).forEach { status ->
                    UsageRules.release(usageOf(status)) shouldBe UsageRules.Release.RELEASE
                }
            }
            it("확정된 건은 해제가 아니라 복원 대상이라 거절한다") {
                UsageRules.release(usageOf(UsageStatus.CONFIRMED)) shouldBe UsageRules.Release.ALREADY_CONFIRMED
            }
            it("끝난 건은 거절한다") {
                UsageStatus.entries.filter { status -> status.closed }.forEach { status ->
                    UsageRules.release(usageOf(status)) shouldBe UsageRules.Release.CLOSED
                }
            }
        }

        describe("restore") {
            it("확정 결과가 아직 없으면 나중에 다시 보내라고 한다(425)") {
                UsageRules.restore(
                    usage = usageOf(UsageStatus.RESERVED),
                    couponExpiresAt = { couponNotRead() },
                    cancelCompletedAt = cancelAt,
                    fault = "CUSTOMER",
                ) shouldBe UsageRules.Restore.TOO_EARLY
            }
            it("확정이 거절됐던 건은 만료·귀책을 보지 않고 해제로 끝낸다") {
                UsageRules.restore(
                    usage = usageOf(UsageStatus.CONFIRM_REJECTED),
                    couponExpiresAt = { couponNotRead() },
                    cancelCompletedAt = cancelAt,
                    fault = "SELLER",
                ) shouldBe UsageRules.Restore.RELEASE
            }
            it("취소 완료 시각에 유효했으면 도착이 늦어도 복원한다") {
                UsageRules.restore(
                    usage = usageOf(UsageStatus.CONFIRMED),
                    couponExpiresAt = { cancelAt.plusSeconds(60) },
                    cancelCompletedAt = cancelAt,
                    fault = "CUSTOMER",
                ) shouldBe UsageRules.Restore.RESTORE
            }
            it("취소 완료 시각에 이미 만료면 고객 귀책은 복원하지 않고 판매자 귀책은 보상한다") {
                UsageRules.restore(
                    usage = usageOf(UsageStatus.CONFIRMED),
                    couponExpiresAt = { cancelAt },
                    cancelCompletedAt = cancelAt,
                    fault = "CUSTOMER",
                ) shouldBe UsageRules.Restore.NOT_RESTORE
                UsageRules.restore(
                    usage = usageOf(UsageStatus.CONFIRMED),
                    couponExpiresAt = { cancelAt },
                    cancelCompletedAt = cancelAt,
                    fault = "SELLER",
                ) shouldBe UsageRules.Restore.COMPENSATE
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
