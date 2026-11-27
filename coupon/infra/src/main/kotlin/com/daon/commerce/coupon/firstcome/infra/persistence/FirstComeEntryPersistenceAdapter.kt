package com.daon.commerce.coupon.firstcome.infra.persistence

import com.daon.commerce.coupon.firstcome.application.dto.FirstComeResult
import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus
import com.daon.commerce.coupon.firstcome.infra.persistence.entity.FirstComeEntryId
import com.daon.commerce.coupon.firstcome.infra.persistence.repository.FirstComeEntryJpaRepository
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

@Repository
@Transactional
class FirstComeEntryPersistenceAdapter(private val firstComeEntryJpaRepository: FirstComeEntryJpaRepository) :
    FirstComeEntryRepository {
    override fun accept(
        templateId: Long,
        userId: Long,
        acceptedAt: Instant,
    ) {
        firstComeEntryJpaRepository.insertAccepted(
            templateId = templateId,
            userId = userId,
            acceptedAt = acceptedAt,
            nextAttemptAt = acceptedAt.plus(FIRST_REPUBLISH_DELAY),
        )
    }

    override fun decide(
        templateId: Long,
        userId: Long,
        status: FirstComeEntryStatus,
        userCouponId: Long?,
        decidedAt: Instant,
    ) {
        firstComeEntryJpaRepository.upsertDecision(
            templateId = templateId,
            userId = userId,
            status = status.name,
            userCouponId = userCouponId,
            decidedAt = decidedAt,
        )
    }

    override fun find(
        templateId: Long,
        userId: Long,
    ): FirstComeResult? {
        val entryId = FirstComeEntryId(templateId = templateId, userId = userId)
        return firstComeEntryJpaRepository.findByIdOrNull(entryId)?.toResult()
    }

    override fun dueForRepublish(
        now: Instant,
        limit: Int,
    ): List<IssueFirstComeCommand> {
        return firstComeEntryJpaRepository
            .findAllByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
                status = FirstComeEntryStatus.ACCEPTED,
                now = now,
                limit = Limit.of(limit),
            ).map { entry -> entry.toIssueCommand() }
    }

    override fun markRepublished(
        templateId: Long,
        userId: Long,
        republishedAt: Instant,
    ): Int {
        firstComeEntryJpaRepository.pushBackRepublish(
            templateId = templateId,
            userId = userId,
            republishedAt = republishedAt,
        )
        return firstComeEntryJpaRepository.findRepublishCount(templateId = templateId, userId = userId) ?: 0
    }

    override fun takenUsers(templateId: Long): List<Long> {
        return firstComeEntryJpaRepository.findUserIds(
            templateId = templateId,
            statuses = listOf(FirstComeEntryStatus.ACCEPTED, FirstComeEntryStatus.ISSUED),
        )
    }

    companion object {
        private val FIRST_REPUBLISH_DELAY: Duration = Duration.ofSeconds(60)
    }
}
