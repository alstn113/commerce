package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.usage.application.dto.RestoreUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.COMPENSATION_VALIDITY
import commerce.coupon.usage.domain.CommandSequence
import commerce.coupon.usage.domain.FAULTS
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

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
        if (command.fault !in FAULTS) {
            return UsageCommandResult(UsageOutcome.BAD_FAULT)
        }
        val usageId = command.usageId
        val hash = usageCommandHandler.hash(COMMAND_NAME, usageId, command.cancelCompletedAt, command.fault)
        val usage = usageRepository.lock(usageId) ?: return UsageCommandResult(UsageOutcome.USAGE_NOT_FOUND)
        val replayed = usageCommandHandler.replay(usageId = usageId, sequence = CommandSequence.FINISH, hash = hash)
        if (replayed != null) {
            return replayed
        }
        val owner by lazy { userCouponRepository.lockOwner(usage.userCouponId) }
        val now = clock.instant()
        val decision =
            UsageRules.restore(
                usage = usage,
                couponExpiresAt = { owner.expiresAt },
                cancelCompletedAt = command.cancelCompletedAt,
                fault = command.fault,
            )
        return when (decision) {
            UsageRules.Restore.TOO_EARLY -> {
                UsageCommandResult(UsageOutcome.CONFIRM_PENDING)
            }

            UsageRules.Restore.RELEASE -> {
                usageReleaseHandler.release(usage = usage, hash = hash, command = COMMAND_NAME)
            }

            UsageRules.Restore.RESTORE -> {
                check(
                    userCouponRepository.moveIfHeldBy(
                        userCouponId = usage.userCouponId,
                        attemptId = usage.attemptId,
                        from = UserCouponStatus.USED,
                        to = UserCouponStatus.ISSUED,
                    ),
                )
                usageRepository.setStatus(usageId = usageId, status = UsageStatus.RESTORED, now = now)
                record(usageId = usageId, hash = hash, result = UsageCommandResult(UsageOutcome.RESTORED))
            }

            UsageRules.Restore.NOT_RESTORE -> {
                usageRepository.setStatus(usageId = usageId, status = UsageStatus.NOT_RESTORED, now = now)
                record(usageId = usageId, hash = hash, result = UsageCommandResult(UsageOutcome.NOT_RESTORED))
            }

            UsageRules.Restore.COMPENSATE -> {
                val expiresAt = now.plus(COMPENSATION_VALIDITY)
                val compensationCouponId =
                    userCouponRepository.insert(
                        userId = owner.userId,
                        templateId = owner.templateId,
                        expiresAt = expiresAt,
                        source = COMPENSATION_SOURCE,
                        issueKey = null,
                        sourceUsageId = usageId,
                        now = now,
                    )
                usageRepository.setStatus(usageId = usageId, status = UsageStatus.COMPENSATED, now = now)
                record(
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

            UsageRules.Restore.CLOSED -> {
                UsageCommandResult(UsageOutcome.USAGE_CLOSED, usageStatus = usage.status)
            }
        }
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
        private const val COMPENSATION_SOURCE = "COMPENSATION"
    }
}
