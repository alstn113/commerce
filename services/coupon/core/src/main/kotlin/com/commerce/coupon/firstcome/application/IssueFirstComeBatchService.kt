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
    private val cache: FirstComeIssueResultCache,
    private val transaction: TransactionTemplate,
    private val clock: Clock,
) {
    operator fun invoke(templateId: Long, requests: List<Long>) {
        if (requests.isEmpty()) {
            return
        }
        val results = checkNotNull(transaction.execute { decide(templateId, requests.distinct()) })
        for ((user, result) in results) {
            cache.store(templateId, user, result)
        }
    }

    private fun decide(templateId: Long, users: List<Long>): Map<Long, FirstComeIssueResult> {
        // 기존 단건 발급과 같은 행을 잠근 뒤 결과를 조회합니다.
        val count = checkNotNull(templateRepository.lockIssuedCount(templateId))
        val template = templateRepository.find(templateId)
        val previous = firstComeBatchStore.findResults(templateId, users)
        val fresh = users.filterNot(previous::containsKey)
        if (fresh.isEmpty()) {
            return previous
        }
        val remaining = if (template.firstCome) (template.maxIssueCount - count).coerceAtLeast(0) else 0
        val winners = fresh.take(remaining)
        val now = clock.instant()
        val coupons = if (winners.isEmpty()) {
            emptyMap()
        } else {
            val issued = firstComeBatchStore.issue(templateId, winners, template.expiresAt(now), now)
            firstComeBatchStore.addIssued(templateId, issued.size)
            issued
        }
        val newResults = fresh.associateWith { user ->
            val id = coupons[user]
            val status = if (id == null) FirstComeIssueResultStatus.REJECTED else FirstComeIssueResultStatus.ISSUED
            FirstComeIssueResult(status, id)
        }
        firstComeBatchStore.saveResults(templateId, newResults, now)
        return previous + newResults
    }
}
