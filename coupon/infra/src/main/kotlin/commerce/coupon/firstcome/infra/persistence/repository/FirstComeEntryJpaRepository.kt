package commerce.coupon.firstcome.infra.persistence.repository

import commerce.coupon.firstcome.infra.persistence.entity.FirstComeEntryEntity
import commerce.coupon.firstcome.infra.persistence.entity.FirstComeEntryId
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface FirstComeEntryJpaRepository : JpaRepository<FirstComeEntryEntity, FirstComeEntryId> {
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery(
        """
        INSERT IGNORE INTO first_come_entries(template_id, user_id, status, accepted_at, next_attempt_at)
        VALUES (:templateId, :userId, 'ACCEPTED', :acceptedAt, :nextAttemptAt)
        """,
    )
    fun insertAcceptedIfAbsent(
        templateId: Long,
        userId: Long,
        acceptedAt: Instant,
        nextAttemptAt: Instant,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery(
        """
        INSERT INTO first_come_entries(template_id, user_id, status, user_coupon_id, decided_at)
        VALUES (:templateId, :userId, :status, :userCouponId, :decidedAt)
        ON DUPLICATE KEY UPDATE
          user_coupon_id = IF(status = 'ISSUED', user_coupon_id, VALUES(user_coupon_id)),
          decided_at = IF(status = 'ISSUED', decided_at, VALUES(decided_at)),
          status = IF(status = 'ISSUED', status, VALUES(status))
        """,
    )
    fun upsertDecision(
        templateId: Long,
        userId: Long,
        status: String,
        userCouponId: Long?,
        decidedAt: Instant,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery(
        """
        UPDATE first_come_entries
        SET republish_count = republish_count + 1,
            next_attempt_at = DATE_ADD(:republishedAt, INTERVAL LEAST(POW(2, LEAST(republish_count, 5)), 30) MINUTE)
        WHERE template_id = :templateId AND user_id = :userId AND status = 'ACCEPTED'
        """,
    )
    fun pushBackRepublish(
        templateId: Long,
        userId: Long,
        republishedAt: Instant,
    ): Int

    @Query(
        """
        select entry.republishCount from FirstComeEntryEntity entry
        where entry.templateId = :templateId and entry.userId = :userId
        """,
    )
    fun findRepublishCount(
        templateId: Long,
        userId: Long,
    ): Int?

    fun findAllByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
        status: String,
        now: Instant,
        limit: Limit,
    ): List<FirstComeEntryEntity>

    @Query(
        """
        select entry.userId from FirstComeEntryEntity entry
        where entry.templateId = :templateId and entry.status in :statuses
        """,
    )
    fun findUserIds(
        templateId: Long,
        statuses: List<String>,
    ): List<Long>
}
