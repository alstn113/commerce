package com.daon.commerce.order.payment.domain

import com.daon.commerce.order.common.domain.CancelFault
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class PaymentAttemptTest :
    DescribeSpec({
        fun attempt(
            status: AttemptStatus,
            userCouponId: Long? = 9,
            amount: Long? = 17_000,
        ): PaymentAttempt {
            return PaymentAttempt(
                id = "a",
                orderId = 1,
                status = status,
                userCouponId = userCouponId,
                usageId = userCouponId?.let { couponId -> "a_$couponId" },
                discount = 3_000,
                amount = amount,
            )
        }

        fun settlement(payOut: Long): PgSettlement {
            return PgSettlement(
                attemptId = "a",
                amount = 10_000,
                fees = 330,
                payOut = payOut,
            )
        }

        describe("결제창 재진입") {
            it("같은 쿠폰의 READY 시도는 다시 쓴다") {
                attempt(AttemptStatus.READY).reusableFor(9) shouldBe true
            }
            it("쿠폰이 다르면 다시 쓰지 않는다") {
                attempt(AttemptStatus.READY).reusableFor(8) shouldBe false
            }
            it("쿠폰 없이 연 READY 시도는 쿠폰 없는 재진입에만 쓴다") {
                attempt(AttemptStatus.READY, userCouponId = null).reusableFor(null) shouldBe true
                attempt(AttemptStatus.READY, userCouponId = null).reusableFor(9) shouldBe false
            }
            it("READY가 아니면 다시 쓰지 않는다") {
                attempt(AttemptStatus.RESERVING).reusableFor(9) shouldBe false
            }
        }
        describe("승인 요청 금액 대조") {
            it("저장한 금액과 같아야 맞다") {
                attempt(AttemptStatus.READY).amountMatches(17_000) shouldBe true
                attempt(AttemptStatus.READY).amountMatches(16_999) shouldBe false
            }
            it("금액을 고정하기 전이면 어떤 금액도 맞지 않는다") {
                attempt(AttemptStatus.RESERVING, amount = null).amountMatches(17_000) shouldBe false
            }
        }
        describe("해제 뒤 상태") {
            it("쿠폰이 있으면 해제 확인을 기다린다") {
                AttemptStatus.afterRelease("a_9") shouldBe AttemptStatus.RELEASING
            }
            it("쿠폰이 없으면 바로 닫는다") {
                AttemptStatus.afterRelease(null) shouldBe AttemptStatus.CLOSED
            }
        }
        describe("PG 결론을 반영할 수 있는 상태") {
            it("PAYING·UNKNOWN·MANUAL_REVIEW뿐이다") {
                AttemptStatus.entries.filter { status -> status.awaitingPgResult } shouldBe
                    listOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN, AttemptStatus.MANUAL_REVIEW)
            }
            it("대사로 확인하는 상태는 PAYING·UNKNOWN뿐이다") {
                AttemptStatus.RECONCILABLE shouldBe setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN)
            }
        }
        describe("정산 줄") {
            it("지급액이 금액에서 수수료를 뺀 값이면 맞다") {
                settlement(payOut = 9_670).payOutConsistent shouldBe true
                settlement(payOut = 9_600).payOutConsistent shouldBe false
            }
        }
        describe("취소 사유") {
            it("PG에 보내는 사유는 귀책마다 정해져 있다") {
                CancelFault.CUSTOMER.pgReason shouldBe "고객 요청"
                CancelFault.SELLER.pgReason shouldBe "판매자 사정"
            }
        }
    })
