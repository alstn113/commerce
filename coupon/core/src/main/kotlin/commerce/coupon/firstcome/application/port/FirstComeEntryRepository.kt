package commerce.coupon.firstcome.application.port

import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.domain.FirstComeEntryStatus
import java.time.Instant

interface FirstComeEntryRepository {
    fun accept(
        templateId: Long,
        userId: Long,
        acceptedAt: Instant,
    )

    fun decide(
        templateId: Long,
        userId: Long,
        status: FirstComeEntryStatus,
        userCouponId: Long?,
        decidedAt: Instant,
    )

    fun find(
        templateId: Long,
        userId: Long,
    ): FirstComeResult?

    fun dueForRepublish(
        now: Instant,
        limit: Int,
    ): List<IssueFirstComeCommand>

    fun markRepublished(
        templateId: Long,
        userId: Long,
        republishedAt: Instant,
    ): Int

    fun takenUsers(templateId: Long): List<Long>
}
