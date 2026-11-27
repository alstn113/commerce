package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CommandSequence
import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.UsageStatus
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class UsageReleaseHandler(
    private val usageRepository: UsageRepository,
    private val userCouponRepository: UserCouponRepository,
    private val usageCommandHandler: UsageCommandHandler,
    private val clock: Clock,
) {
    fun release(
        usage: CouponUsage,
        hash: String,
        command: String,
    ): UsageCommandResult {
        check(
            userCouponRepository.move(
                userCouponId = usage.userCouponId,
                attemptId = usage.attemptId,
                from = UserCouponStatus.RESERVED,
                to = UserCouponStatus.ISSUED,
            ),
        )
        usageRepository.setStatus(usageId = usage.usageId, status = UsageStatus.RELEASED, now = clock.instant())
        return usageCommandHandler.record(
            usageId = usage.usageId,
            sequence = CommandSequence.FINISH,
            command = command,
            hash = hash,
            result = UsageCommandResult(UsageOutcome.RELEASED),
        )
    }
}
