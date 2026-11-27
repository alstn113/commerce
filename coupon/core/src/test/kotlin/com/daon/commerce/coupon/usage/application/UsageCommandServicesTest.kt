package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.common.application.dto.ReservableCoupon
import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import com.daon.commerce.coupon.common.domain.UserCoupon
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.usage.application.dto.ConfirmUsageCommand
import com.daon.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.daon.commerce.coupon.usage.application.dto.ReserveCouponCommand
import com.daon.commerce.coupon.usage.application.dto.RestoreUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.CommandLogRepository
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CancelFault
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.ReleaseReason
import com.daon.commerce.coupon.usage.domain.UsageStatus
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant

class UsageCommandServicesTest :
    DescribeSpec({
        val clock = Clock.systemUTC()
        val cancelAt = Instant.parse("2026-11-26T14:59:00Z")

        fun usageOf(status: UsageStatus): CouponUsage {
            return CouponUsage(usageId = "a_1", attemptId = "a", userCouponId = 1, status = status, discount = 3_000)
        }

        fun usageRepositoryOf(usage: CouponUsage?): UsageRepository {
            return mockk(relaxed = true) {
                every { lock("a_1") } returns usage
            }
        }

        fun userCouponRepositoryOf(
            status: UserCouponStatus = UserCouponStatus.USED,
            expiresAt: Instant = cancelAt,
        ): UserCouponRepository {
            val coupon =
                UserCoupon(
                    id = 1,
                    userId = 7,
                    templateId = 3,
                    status = status,
                    holderAttemptId = "b",
                    expiresAt = expiresAt,
                    source = CouponSource.ISSUE,
                )
            return mockk(relaxed = true) {
                every { find(1) } returns coupon
                every { lock(1) } returns coupon
                every { move(any(), any(), any(), any()) } returns true
                every { insert(any(), any(), any(), any(), any(), any(), any()) } returns 9
            }
        }

        val commandLogRepository =
            mockk<CommandLogRepository>(relaxed = true) {
                every { find(any(), any()) } returns null
            }
        val usageCommandHandler = UsageCommandHandler(commandLogRepository = commandLogRepository, clock = clock)

        fun releaseHandlerOf(
            usageRepository: UsageRepository,
            userCouponRepository: UserCouponRepository,
        ): UsageReleaseHandler {
            return UsageReleaseHandler(
                usageRepository = usageRepository,
                userCouponRepository = userCouponRepository,
                usageCommandHandler = usageCommandHandler,
                clock = clock,
            )
        }

        describe("reserve") {
            val discountPolicy =
                DiscountPolicy(type = "RATE", value = 10, maxDiscount = 5_000, minOrderAmount = 10_000)
            val ownCoupon = ReservableCoupon(userId = 7, expiresAt = cancelAt, discountPolicy = discountPolicy)

            fun reserve(
                coupon: ReservableCoupon?,
                finalOrderAmount: Long = 20_000,
                reserved: Boolean = true,
                status: UserCouponStatus = UserCouponStatus.ISSUED,
            ): UsageCommandResult {
                val userCouponRepository = userCouponRepositoryOf(status = status)
                every { userCouponRepository.findReservable(1) } returns coupon
                every { userCouponRepository.reserve(any(), any(), any(), any()) } returns reserved
                val service =
                    ReserveCouponService(
                        usageRepository = usageRepositoryOf(usage = null),
                        userCouponRepository = userCouponRepository,
                        usageCommandHandler = usageCommandHandler,
                        clock = clock,
                    )
                val command =
                    ReserveCouponCommand(
                        userCouponId = 1,
                        orderId = 5,
                        paymentAttemptId = "a",
                        userId = 7,
                        finalOrderAmount = finalOrderAmount,
                    )
                return service(command)
            }

            it("주인이 최소 금액 이상으로 예약하면 최종 금액으로 할인액을 고정한다") {
                reserve(ownCoupon) shouldBe
                    UsageCommandResult(UsageOutcome.RESERVED, usageId = "a_1", discountAmount = 2_000)
            }
            it("쿠폰이 없으면 찾을 수 없다고 답한다") {
                reserve(null).outcome shouldBe UsageOutcome.COUPON_NOT_FOUND
            }
            it("남의 쿠폰은 없는 쿠폰처럼 답한다") {
                reserve(ownCoupon.copy(userId = 2)).outcome shouldBe UsageOutcome.COUPON_NOT_FOUND
            }
            it("최종 금액이 최소 주문 금액보다 작으면 거절한다") {
                reserve(ownCoupon, finalOrderAmount = 9_999).outcome shouldBe UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET
            }
            it("경합에서 졌는데 쿠폰이 발급 상태로 남아 있으면 만료 때문이다") {
                reserve(ownCoupon, reserved = false, status = UserCouponStatus.ISSUED).outcome shouldBe
                    UsageOutcome.COUPON_EXPIRED
            }
            it("경합에서 졌는데 다른 시도가 쥐었거나 썼으면 점유 때문이다") {
                listOf(UserCouponStatus.RESERVED, UserCouponStatus.USED).forEach { status ->
                    reserve(ownCoupon, reserved = false, status = status) shouldBe
                        UsageCommandResult(UsageOutcome.COUPON_HELD, holderAttemptId = "b")
                }
            }
        }

        describe("confirm") {
            fun confirm(
                usage: CouponUsage,
                discountAmount: Long,
                usageRepository: UsageRepository = usageRepositoryOf(usage),
            ): UsageCommandResult {
                val service =
                    ConfirmUsageService(
                        usageRepository = usageRepository,
                        userCouponRepository = userCouponRepositoryOf(),
                        usageCommandHandler = usageCommandHandler,
                        clock = clock,
                    )
                val command =
                    ConfirmUsageCommand(
                        usageId = "a_1",
                        discountAmount = discountAmount,
                        sequence = CommandSequence.CONFIRM,
                    )
                return service(command)
            }

            it("예약 상태에서 같은 할인액이면 확정한다") {
                val usage = usageOf(UsageStatus.RESERVED)
                val usageRepository = usageRepositoryOf(usage)
                confirm(usage, 3_000, usageRepository).outcome shouldBe UsageOutcome.CONFIRMED
                verify { usageRepository.setStatus("a_1", UsageStatus.CONFIRMED, any()) }
            }
            it("예약 때와 할인액이 다르면 금액 불일치로 거절한다") {
                val usage = usageOf(UsageStatus.RESERVED)
                val usageRepository = usageRepositoryOf(usage)
                confirm(usage, 2_999, usageRepository) shouldBe
                    UsageCommandResult(UsageOutcome.AMOUNT_MISMATCH, reservedDiscount = 3_000)
                verify { usageRepository.setStatus("a_1", UsageStatus.CONFIRM_REJECTED, any()) }
            }
            it("예약이 아니면 예약 없음으로 답한다") {
                UsageStatus.entries.filter { status -> status != UsageStatus.RESERVED }.forEach { status ->
                    confirm(usageOf(status), 3_000).outcome shouldBe UsageOutcome.NO_RESERVATION
                }
            }
        }

        describe("release") {
            fun release(usage: CouponUsage): UsageCommandResult {
                val usageRepository = usageRepositoryOf(usage)
                val userCouponRepository = userCouponRepositoryOf()
                val service =
                    ReleaseUsageService(
                        usageRepository = usageRepository,
                        usageReleaseHandler = releaseHandlerOf(usageRepository, userCouponRepository),
                        usageCommandHandler = usageCommandHandler,
                        clock = clock,
                    )
                val command =
                    ReleaseUsageCommand(
                        usageId = "a_1",
                        reason = ReleaseReason.PAYMENT_FAILED,
                        sequence = CommandSequence.FINISH,
                    )
                return service(command)
            }

            it("예약·확정 거절 상태는 해제한다") {
                listOf(UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED).forEach { status ->
                    release(usageOf(status)).outcome shouldBe UsageOutcome.RELEASED
                }
            }
            it("확정된 건은 해제가 아니라 복원 대상이라 거절한다") {
                release(usageOf(UsageStatus.CONFIRMED)).outcome shouldBe UsageOutcome.ALREADY_CONFIRMED
            }
            it("끝난 건은 거절한다") {
                UsageStatus.entries.filter { status -> status.closed }.forEach { status ->
                    release(usageOf(status)).outcome shouldBe UsageOutcome.USAGE_CLOSED
                }
            }
        }

        describe("restore") {
            fun restore(
                usage: CouponUsage,
                fault: CancelFault,
                userCouponRepository: UserCouponRepository = userCouponRepositoryOf(),
            ): UsageCommandResult {
                val usageRepository = usageRepositoryOf(usage)
                val service =
                    RestoreUsageService(
                        usageRepository = usageRepository,
                        userCouponRepository = userCouponRepository,
                        usageReleaseHandler = releaseHandlerOf(usageRepository, userCouponRepository),
                        usageCommandHandler = usageCommandHandler,
                        clock = clock,
                    )
                val command =
                    RestoreUsageCommand(
                        usageId = "a_1",
                        cancelCompletedAt = cancelAt,
                        fault = fault,
                        sequence = CommandSequence.FINISH,
                    )
                return service(command)
            }

            it("확정 결과가 아직 없으면 쿠폰을 읽지 않고 나중에 다시 보내라고 한다(425)") {
                val userCouponRepository = userCouponRepositoryOf()
                restore(usageOf(UsageStatus.RESERVED), CancelFault.CUSTOMER, userCouponRepository).outcome shouldBe
                    UsageOutcome.CONFIRM_PENDING
                verify(exactly = 0) { userCouponRepository.lock(any()) }
            }
            it("확정이 거절됐던 건은 만료·귀책을 보지 않고 해제로 끝낸다") {
                val userCouponRepository = userCouponRepositoryOf()
                val usage = usageOf(UsageStatus.CONFIRM_REJECTED)
                restore(usage, CancelFault.SELLER, userCouponRepository).outcome shouldBe UsageOutcome.RELEASED
                verify(exactly = 0) { userCouponRepository.lock(any()) }
            }
            it("취소 완료 시각에 유효했으면 도착이 늦어도 복원한다") {
                val userCouponRepository = userCouponRepositoryOf(expiresAt = cancelAt.plusSeconds(60))
                restore(usageOf(UsageStatus.CONFIRMED), CancelFault.CUSTOMER, userCouponRepository).outcome shouldBe
                    UsageOutcome.RESTORED
            }
            it("취소 완료 시각에 이미 만료면 고객 귀책은 복원하지 않고 판매자 귀책은 보상한다") {
                restore(usageOf(UsageStatus.CONFIRMED), CancelFault.CUSTOMER).outcome shouldBe
                    UsageOutcome.NOT_RESTORED
                restore(usageOf(UsageStatus.CONFIRMED), CancelFault.SELLER).outcome shouldBe
                    UsageOutcome.COMPENSATED
            }
        }
    })
