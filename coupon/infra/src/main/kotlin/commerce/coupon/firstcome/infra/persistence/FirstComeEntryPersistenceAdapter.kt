package commerce.coupon.firstcome.infra.persistence

import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.infra.persistence.entity.FirstComeEntryId
import commerce.coupon.firstcome.infra.persistence.repository.FirstComeEntryJpaRepository
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

@Repository
@Transactional
class FirstComeEntryPersistenceAdapter(private val entries: FirstComeEntryJpaRepository) : FirstComeEntryRepository {
    override fun accept(
        templateId: Long,
        userId: Long,
        at: Instant,
    ) {
        entries.insertAcceptedIfAbsent(
            templateId = templateId,
            userId = userId,
            acceptedAt = at,
            nextAttemptAt = at.plus(FIRST_REPUBLISH_DELAY),
        )
    }

    override fun decide(
        templateId: Long,
        userId: Long,
        status: String,
        userCouponId: Long?,
        now: Instant,
    ) {
        entries.upsertDecision(
            templateId = templateId,
            userId = userId,
            status = status,
            userCouponId = userCouponId,
            decidedAt = now,
        )
    }

    override fun find(
        templateId: Long,
        userId: Long,
    ): FirstComeResult? = entries.findByIdOrNull(FirstComeEntryId(templateId, userId))?.toResult()

    override fun dueForRepublish(
        now: Instant,
        limit: Int,
    ): List<IssueFirstComeCommand> =
        entries
            .findAllByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(ACCEPTED, now, Limit.of(limit))
            .map { it.toIssueCommand() }

    override fun markRepublished(
        templateId: Long,
        userId: Long,
        next: Instant,
    ): Int {
        entries.pushBackRepublish(templateId, userId, next)
        return entries.findRepublishCount(templateId, userId) ?: 0
    }

    override fun takenUsers(templateId: Long): List<Long> = entries.findUserIds(templateId, listOf(ACCEPTED, ISSUED))

    companion object {
        private const val ACCEPTED = "ACCEPTED"
        private const val ISSUED = "ISSUED"
        private val FIRST_REPUBLISH_DELAY: Duration = Duration.ofSeconds(60)
    }
}
