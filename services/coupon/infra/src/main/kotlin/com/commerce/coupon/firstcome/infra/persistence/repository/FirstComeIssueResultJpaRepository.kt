package com.commerce.coupon.firstcome.infra.persistence.repository

import com.commerce.coupon.firstcome.infra.persistence.entity.FirstComeIssueResultEntity
import com.commerce.coupon.firstcome.infra.persistence.entity.FirstComeIssueResultId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import java.time.Instant

interface FirstComeIssueResultJpaRepository : JpaRepository<FirstComeIssueResultEntity, FirstComeIssueResultId> {
    @Modifying
    @NativeQuery(
        """
        INSERT INTO first_come_issue_results(template_id, user_id, status, user_coupon_id, decided_at)
        VALUES (:templateId, :userId, :status, :userCouponId, :decidedAt)
        ON DUPLICATE KEY UPDATE template_id = first_come_issue_results.template_id
        """,
    )
    fun insertDecision(
        templateId: Long,
        userId: Long,
        status: String,
        userCouponId: Long?,
        decidedAt: Instant,
    ): Int
}
