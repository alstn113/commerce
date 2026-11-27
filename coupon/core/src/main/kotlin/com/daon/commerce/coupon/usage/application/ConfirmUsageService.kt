package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.usage.application.dto.ConfirmUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ConfirmUsageService(
    private val usageRepository: UsageRepository,
    private val userCouponRepository: UserCouponRepository,
    private val usageCommandHandler: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: ConfirmUsageCommand): UsageCommandResult {
        if (command.sequence != CommandSequence.CONFIRM) {
            return UsageCommandResult(UsageOutcome.BAD_SEQ)
        }
        val usageId = command.usageId
        val hash = usageCommandHandler.hash(COMMAND_NAME, usageId, command.discountAmount)
        val usage = usageRepository.lock(usageId) ?: return UsageCommandResult(UsageOutcome.USAGE_NOT_FOUND)
        val replayed =
            usageCommandHandler.replay(usageId = usageId, sequence = CommandSequence.CONFIRM, hash = hash)
        if (replayed != null) {
            return replayed
        }
        if (usage.status != UsageStatus.RESERVED) {
            return UsageCommandResult(UsageOutcome.NO_RESERVATION, usageStatus = usage.status)
        }
        val now = clock.instant()
        if (command.discountAmount != usage.discount) {
            usageRepository.setStatus(usageId = usageId, status = UsageStatus.CONFIRM_REJECTED, now = now)
            return record(
                usageId = usageId,
                hash = hash,
                result = UsageCommandResult(UsageOutcome.AMOUNT_MISMATCH, reservedDiscount = usage.discount),
            )
        }
        check(
            userCouponRepository.move(
                userCouponId = usage.userCouponId,
                attemptId = usage.attemptId,
                from = UserCouponStatus.RESERVED,
                to = UserCouponStatus.USED,
            ),
        )
        usageRepository.setStatus(usageId = usageId, status = UsageStatus.CONFIRMED, now = now)
        return record(usageId = usageId, hash = hash, result = UsageCommandResult(UsageOutcome.CONFIRMED))
    }

    private fun record(
        usageId: String,
        hash: String,
        result: UsageCommandResult,
    ): UsageCommandResult {
        return usageCommandHandler.record(
            usageId = usageId,
            sequence = CommandSequence.CONFIRM,
            command = COMMAND_NAME,
            hash = hash,
            result = result,
        )
    }

    companion object {
        private const val COMMAND_NAME = "confirm"
    }
}
