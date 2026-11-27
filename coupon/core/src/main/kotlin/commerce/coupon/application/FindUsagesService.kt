package commerce.coupon.application

import commerce.coupon.application.dto.UsageHistoryView
import commerce.coupon.application.exception.UsageNotFoundException
import commerce.coupon.application.port.CommandLogRepository
import commerce.coupon.application.port.UsageRepository
import org.springframework.stereotype.Service

@Service
class FindUsagesService(private val usages: UsageRepository, private val log: CommandLogRepository) {
    operator fun invoke(usageId: String?, paymentAttemptId: String?): List<UsageHistoryView> {
        val rows = usages.findByUsageOrAttempt(usageId, paymentAttemptId)
        if (rows.isEmpty()) throw UsageNotFoundException(usageId, paymentAttemptId)
        return rows.map { u -> UsageHistoryView(u.usageId, u.status, u.discount, log.list(u.usageId)) }
    }
}
