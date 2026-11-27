package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.UsageStatus
import com.daon.commerce.coupon.usage.domain.parseUsageId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReleaseUsageService(
    private val usageRepository: UsageRepository,
    private val usageReleaseHandler: UsageReleaseHandler,
    private val usageCommandHandler: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: ReleaseUsageCommand): UsageCommandResult {
        if (command.sequence != CommandSequence.FINISH) {
            return UsageCommandResult(UsageOutcome.BAD_SEQ)
        }
        val usageId = command.usageId
        val hash = usageCommandHandler.hash(COMMAND_NAME, usageId, command.reason)
        val usage = usageRepository.lock(usageId) ?: return recordTombstone(usageId = usageId, hash = hash)
        val replayed = usageCommandHandler.replay(usageId = usageId, sequence = CommandSequence.FINISH, hash = hash)
        if (replayed != null) {
            return replayed
        }
        return when (usage.status) {
            UsageStatus.RESERVED, UsageStatus.CONFIRM_REJECTED -> {
                usageReleaseHandler.release(usage = usage, hash = hash, command = COMMAND_NAME)
            }

            UsageStatus.CONFIRMED -> {
                UsageCommandResult(UsageOutcome.ALREADY_CONFIRMED)
            }

            else -> {
                UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = usage.status)
            }
        }
    }

    private fun recordTombstone(
        usageId: String,
        hash: String,
    ): UsageCommandResult {
        val (attemptId, couponId) = parseUsageId(usageId) ?: return UsageCommandResult(UsageOutcome.BAD_USAGE_ID)
        usageRepository.insert(
            usageId = usageId,
            orderId = null,
            attemptId = attemptId,
            userCouponId = couponId,
            status = UsageStatus.RELEASED,
            discount = null,
            now = clock.instant(),
        )
        return usageCommandHandler.record(
            usageId = usageId,
            sequence = CommandSequence.FINISH,
            command = COMMAND_NAME,
            hash = hash,
            result = UsageCommandResult(UsageOutcome.RELEASED, tombstone = true),
        )
    }

    companion object {
        private const val COMMAND_NAME = "release"
    }
}
