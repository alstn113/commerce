package commerce.coupon.usage.application

import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.usage.application.dto.ConfirmUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CommandSequence
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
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
        val now = clock.instant()
        return when (UsageRules.confirm(usage = usage, requestedDiscount = command.discountAmount)) {
            UsageRules.Confirm.NO_RESERVATION -> {
                UsageCommandResult(UsageOutcome.NO_RESERVATION, usageStatus = usage.status)
            }

            UsageRules.Confirm.REJECT_AMOUNT -> {
                usageRepository.setStatus(usageId = usageId, status = UsageStatus.CONFIRM_REJECTED, now = now)
                usageCommandHandler.record(
                    usageId = usageId,
                    sequence = CommandSequence.CONFIRM,
                    command = COMMAND_NAME,
                    hash = hash,
                    result = UsageCommandResult(UsageOutcome.AMOUNT_MISMATCH, reservedDiscount = usage.discount),
                )
            }

            UsageRules.Confirm.CONFIRM -> {
                check(
                    userCouponRepository.moveIfHeldBy(
                        userCouponId = usage.userCouponId,
                        attemptId = usage.attemptId,
                        from = UserCouponStatus.RESERVED,
                        to = UserCouponStatus.USED,
                    ),
                )
                usageRepository.setStatus(usageId = usageId, status = UsageStatus.CONFIRMED, now = now)
                usageCommandHandler.record(
                    usageId = usageId,
                    sequence = CommandSequence.CONFIRM,
                    command = COMMAND_NAME,
                    hash = hash,
                    result = UsageCommandResult(UsageOutcome.CONFIRMED),
                )
            }
        }
    }

    companion object {
        private const val COMMAND_NAME = "confirm"
    }
}
