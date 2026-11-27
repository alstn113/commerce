package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.usage.application.dto.UsageHistoryResult
import com.daon.commerce.coupon.usage.application.dto.UsageSearchQuery
import com.daon.commerce.coupon.usage.application.exception.UsageNotFoundException
import com.daon.commerce.coupon.usage.application.port.CommandLogRepository
import com.daon.commerce.coupon.usage.application.port.UsageRepository
import org.springframework.stereotype.Service

@Service
class FindUsagesService(
    private val usageRepository: UsageRepository,
    private val commandLogRepository: CommandLogRepository,
) {
    operator fun invoke(query: UsageSearchQuery): List<UsageHistoryResult> {
        val usages =
            usageRepository.findByUsageOrAttempt(usageId = query.usageId, attemptId = query.paymentAttemptId)
        if (usages.isEmpty()) {
            throw UsageNotFoundException(usageId = query.usageId, paymentAttemptId = query.paymentAttemptId)
        }
        return usages.map { usage ->
            UsageHistoryResult(
                usageId = usage.usageId,
                status = usage.status,
                discountAmount = usage.discount,
                commands = commandLogRepository.list(usage.usageId),
            )
        }
    }
}
