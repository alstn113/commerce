package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class IssueFirstComeBatchService(
    private val templateRepository: TemplateRepository,
    private val firstComeBatchStore: FirstComeBatchStore,
    private val firstComeIssueResultCache: FirstComeIssueResultCache,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    operator fun invoke(templateId: Long, requestedUserIds: List<Long>) {
        if (requestedUserIds.isEmpty()) {
            return
        }
        val results = checkNotNull(transactionTemplate.execute { decide(templateId, requestedUserIds.distinct()) })
        for ((userId, result) in results) {
            firstComeIssueResultCache.store(templateId, userId, result)
        }
    }

    private fun decide(templateId: Long, userIds: List<Long>): Map<Long, FirstComeIssueResult> {
        // 같은 행사의 발급이 겹쳐도 먼저 커밋된 결과를 재사용하도록 카운터부터 잠급니다.
        val issuedCount = checkNotNull(templateRepository.lockIssuedCount(templateId))
        val template = templateRepository.find(templateId)
        val previousResults = firstComeBatchStore.findResults(templateId, userIds)
        val newUserIds = userIds.filterNot(previousResults::containsKey)
        if (newUserIds.isEmpty()) {
            return previousResults
        }
        val remaining = if (template.firstCome) (template.maxIssueCount - issuedCount).coerceAtLeast(0) else 0
        val issuableUserIds = newUserIds.take(remaining)
        val now = clock.instant()
        val issuedCouponIds = if (issuableUserIds.isEmpty()) {
            emptyMap()
        } else {
            val insertedCouponIds =
                firstComeBatchStore.insertCoupons(
                    templateId = templateId,
                    userIds = issuableUserIds,
                    expiresAt = template.expiresAt(now),
                    now = now,
                )
            firstComeBatchStore.incrementIssuedCount(templateId, insertedCouponIds.size)
            insertedCouponIds
        }
        val newResults = newUserIds.associateWith { userId ->
            val couponId = issuedCouponIds[userId]
            val status = if (couponId ==
                null
            ) {
                FirstComeIssueResultStatus.REJECTED
            } else {
                FirstComeIssueResultStatus.ISSUED
            }
            FirstComeIssueResult(status, couponId)
        }
        firstComeBatchStore.insertResults(templateId, newResults, now)
        return previousResults + newResults
    }
}
