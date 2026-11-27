package commerce.coupon.usage.application

import commerce.coupon.usage.application.dto.UsageHistoryView
import commerce.coupon.usage.application.exception.UsageNotFoundException
import commerce.coupon.usage.application.port.CommandLogRepository
import commerce.coupon.usage.application.port.UsageRepository
import org.springframework.stereotype.Service

@Service
class FindUsagesService(private val usages: UsageRepository, private val log: CommandLogRepository) {
    operator fun invoke(usageId: String?, paymentAttemptId: String?): List<UsageHistoryView> {
        val rows = usages.findByUsageOrAttempt(usageId, paymentAttemptId)
        if (rows.isEmpty()) throw UsageNotFoundException(usageId, paymentAttemptId)
        return rows.map { u -> UsageHistoryView(u.usageId, u.status, u.discount, log.list(u.usageId)) }
    }
}
