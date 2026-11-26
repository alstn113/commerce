package commerce.coupon.application

import org.springframework.stereotype.Service

@Service
class FindUsagesService(private val usages: UsageRepository, private val log: CommandLogRepository) {
    operator fun invoke(usageId: String?, paymentAttemptId: String?): Reply {
        val rows = usages.findByUsageOrAttempt(usageId, paymentAttemptId)
        if (rows.isEmpty()) return Reply.error(Reply.NOT_FOUND, "USAGE_NOT_FOUND")
        return Reply.ok("usages" to rows.map { u ->
            mapOf("usageId" to u.usageId, "status" to u.status.name, "discountAmount" to u.discount,
                "commands" to log.list(u.usageId).map { mapOf("seq" to it.seq, "command" to it.command, "status" to it.code) })
        })
    }
}
