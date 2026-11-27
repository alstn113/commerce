package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.usage.application.dto.RestoreUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CancelFault
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
class RestoreUsageService(
    private val usageRepository: UsageRepository,
    private val userCouponRepository: UserCouponRepository,
    private val usageReleaseHandler: UsageReleaseHandler,
    private val usageCommandHandler: UsageCommandHandler,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: RestoreUsageCommand): UsageCommandResult {
        if (command.sequence != CommandSequence.FINISH) {
            return UsageCommandResult(UsageOutcome.BAD_SEQ)
        }
        val usageId = command.usageId
        val hash = usageCommandHandler.hash(COMMAND_NAME, usageId, command.cancelCompletedAt, command.fault)
        val usage = usageRepository.lock(usageId) ?: return UsageCommandResult(UsageOutcome.USAGE_NOT_FOUND)
        val replayed = usageCommandHandler.replay(usageId = usageId, sequence = CommandSequence.FINISH, hash = hash)
        if (replayed != null) {
            return replayed
        }
        return when (usage.status) {
            UsageStatus.RESERVED -> {
                UsageCommandResult(UsageOutcome.CONFIRM_PENDING)
            }

            UsageStatus.CONFIRM_REJECTED -> {
                usageReleaseHandler.release(usage = usage, hash = hash, command = COMMAND_NAME)
            }

            UsageStatus.CONFIRMED -> {
                restoreConfirmed(usage = usage, command = command, hash = hash)
            }

            else -> {
                UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = usage.status)
            }
        }
    }

    private fun restoreConfirmed(
        usage: CouponUsage,
        command: RestoreUsageCommand,
        hash: String,
    ): UsageCommandResult {
        val usageId = usage.usageId
        val coupon = userCouponRepository.lock(usage.userCouponId)
        val now = clock.instant()
        if (coupon.expiresAt.isAfter(command.cancelCompletedAt)) {
            check(
                userCouponRepository.move(
                    userCouponId = usage.userCouponId,
                    attemptId = usage.attemptId,
                    from = UserCouponStatus.USED,
                    to = UserCouponStatus.ISSUED,
                ),
            )
            usageRepository.setStatus(usageId = usageId, status = UsageStatus.RESTORED, now = now)
            return record(usageId = usageId, hash = hash, result = UsageCommandResult(UsageOutcome.RESTORED))
        }
        if (command.fault == CancelFault.CUSTOMER) {
            usageRepository.setStatus(usageId = usageId, status = UsageStatus.NOT_RESTORED, now = now)
            return record(usageId = usageId, hash = hash, result = UsageCommandResult(UsageOutcome.NOT_RESTORED))
        }
        val expiresAt = now.plus(COMPENSATION_VALIDITY)
        val compensationCouponId =
            userCouponRepository.insert(
                userId = coupon.userId,
                templateId = coupon.templateId,
                expiresAt = expiresAt,
                source = CouponSource.COMPENSATION,
                issueKey = null,
                sourceUsageId = usageId,
                now = now,
            )
        usageRepository.setStatus(usageId = usageId, status = UsageStatus.COMPENSATED, now = now)
        return record(
            usageId = usageId,
            hash = hash,
            result =
            UsageCommandResult(
                UsageOutcome.COMPENSATED,
                compensationCouponId = compensationCouponId,
                expiresAt = expiresAt,
            ),
        )
    }

    private fun record(
        usageId: String,
        hash: String,
        result: UsageCommandResult,
    ): UsageCommandResult {
        return usageCommandHandler.record(
            usageId = usageId,
            sequence = CommandSequence.FINISH,
            command = COMMAND_NAME,
            hash = hash,
            result = result,
        )
    }

    companion object {
        private const val COMMAND_NAME = "restore"
        private val COMPENSATION_VALIDITY: Duration = Duration.ofDays(7)
    }
}
