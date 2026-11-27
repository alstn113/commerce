package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.usage.application.dto.ReserveCouponCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.UsageStatus
import com.daon.commerce.coupon.usage.domain.usageIdOf
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReserveCouponService(
    private val usageRepository: UsageRepository,
    private val userCouponRepository: UserCouponRepository,
    private val usageCommandHandler: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: ReserveCouponCommand): UsageCommandResult {
        val userCouponId = command.userCouponId
        val usageId = usageIdOf(paymentAttemptId = command.paymentAttemptId, userCouponId = userCouponId)
        val hash =
            usageCommandHandler.hash(
                COMMAND_NAME,
                userCouponId,
                command.orderId,
                command.paymentAttemptId,
                command.userId,
                command.finalOrderAmount,
            )
        val existingUsage = usageRepository.lock(usageId)
        if (existingUsage != null) {
            return replayReserve(usage = existingUsage, hash = hash)
        }

        val coupon = userCouponRepository.findReservable(userCouponId)
        if (coupon == null || coupon.userId != command.userId) {
            return UsageCommandResult(UsageOutcome.COUPON_NOT_FOUND)
        }
        if (!coupon.discountPolicy.meetsMinimum(command.finalOrderAmount)) {
            return UsageCommandResult(UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET)
        }
        val discount = coupon.discountPolicy.discountFor(command.finalOrderAmount)
        val now = clock.instant()

        val reserved =
            userCouponRepository.reserve(
                userCouponId = userCouponId,
                userId = command.userId,
                attemptId = command.paymentAttemptId,
                now = now,
            )
        if (!reserved) {
            return answerLostReservation(usageId = usageId, userCouponId = userCouponId, hash = hash)
        }
        usageRepository.insert(
            usageId = usageId,
            orderId = command.orderId,
            attemptId = command.paymentAttemptId,
            userCouponId = userCouponId,
            status = UsageStatus.RESERVED,
            discount = discount,
            now = now,
        )
        return usageCommandHandler.record(
            usageId = usageId,
            sequence = CommandSequence.RESERVE,
            command = COMMAND_NAME,
            hash = hash,
            result = UsageCommandResult(UsageOutcome.RESERVED, usageId = usageId, discountAmount = discount),
        )
    }

    private fun answerLostReservation(
        usageId: String,
        userCouponId: Long,
        hash: String,
    ): UsageCommandResult {
        val committedUsage = usageRepository.lock(usageId)
        if (committedUsage != null) {
            return replayReserve(usage = committedUsage, hash = hash)
        }
        val coupon = userCouponRepository.find(userCouponId)
        if (coupon.status == UserCouponStatus.ISSUED) {
            return UsageCommandResult(UsageOutcome.COUPON_EXPIRED)
        }
        return UsageCommandResult(UsageOutcome.COUPON_HELD, holderAttemptId = coupon.holderAttemptId)
    }

    private fun replayReserve(
        usage: CouponUsage,
        hash: String,
    ): UsageCommandResult {
        if (usage.status.closed) {
            return UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = usage.status)
        }
        return usageCommandHandler.replay(usageId = usage.usageId, sequence = CommandSequence.RESERVE, hash = hash)
            ?: UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = usage.status)
    }

    companion object {
        private const val COMMAND_NAME = "reserve"
    }
}
