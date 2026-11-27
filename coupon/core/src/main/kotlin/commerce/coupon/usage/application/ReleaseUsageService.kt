package commerce.coupon.usage.application

import commerce.coupon.usage.application.dto.ReleaseUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CommandSequence
import commerce.coupon.usage.domain.RELEASE_REASONS
import commerce.coupon.usage.domain.UsageRules
import commerce.coupon.usage.domain.UsageStatus
import commerce.coupon.usage.domain.parseUsageId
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
        if (command.reason !in RELEASE_REASONS) {
            return UsageCommandResult(UsageOutcome.BAD_REASON)
        }
        val usageId = command.usageId
        val hash = usageCommandHandler.hash(COMMAND_NAME, usageId, command.reason)
        val usage = usageRepository.lock(usageId) ?: return recordTombstone(usageId = usageId, hash = hash)
        val replayed = usageCommandHandler.replay(usageId = usageId, sequence = CommandSequence.FINISH, hash = hash)
        if (replayed != null) {
            return replayed
        }
        return when (UsageRules.release(usage)) {
            UsageRules.Release.RELEASE -> {
                usageReleaseHandler.release(usage = usage, hash = hash, command = COMMAND_NAME)
            }

            UsageRules.Release.ALREADY_CONFIRMED -> {
                UsageCommandResult(UsageOutcome.ALREADY_CONFIRMED)
            }

            UsageRules.Release.CLOSED -> {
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
