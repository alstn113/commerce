package com.commerce.coupon.firstcome.infra.persistence

import com.commerce.coupon.firstcome.application.FirstComeIssueResultRepository
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import com.commerce.coupon.firstcome.infra.persistence.entity.FirstComeIssueResultId
import com.commerce.coupon.firstcome.infra.persistence.repository.FirstComeIssueResultJpaRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class FirstComeIssueResultPersistenceAdapter(
    private val firstComeIssueResultJpaRepository: FirstComeIssueResultJpaRepository,
) : FirstComeIssueResultRepository {
    override fun decide(
        templateId: Long,
        userId: Long,
        status: FirstComeIssueResultStatus,
        userCouponId: Long?,
        decidedAt: Instant,
    ) {
        firstComeIssueResultJpaRepository.insertDecision(
            templateId = templateId,
            userId = userId,
            status = status.name,
            userCouponId = userCouponId,
            decidedAt = decidedAt,
        )
    }

    override fun find(templateId: Long, userId: Long): FirstComeIssueResult? {
        val requestId = FirstComeIssueResultId(templateId = templateId, userId = userId)
        return firstComeIssueResultJpaRepository.findByIdOrNull(requestId)?.toResult()
    }
}
