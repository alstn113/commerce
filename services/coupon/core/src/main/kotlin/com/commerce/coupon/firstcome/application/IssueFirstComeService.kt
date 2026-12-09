package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.common.domain.CouponSource
import com.commerce.coupon.common.domain.issueKeyOf
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class IssueFirstComeService(
    private val templateRepository: TemplateRepository,
    private val userCouponRepository: UserCouponRepository,
    private val firstComeIssueResultRepository: FirstComeIssueResultRepository,
    private val firstComeIssueResultCache: FirstComeIssueResultCache,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(command: IssueFirstComeCommand) {
        val result =
            transactionTemplate.execute { issueInTransaction(command) }
                ?: checkNotNull(
                    firstComeIssueResultRepository.find(templateId = command.templateId, userId = command.userId),
                )
        try {
            firstComeIssueResultCache.store(command.templateId, command.userId, result)
        } catch (_: DataAccessException) {
            log.warn("선착순 쿠폰 발급 결과를 Valkey에 반영하지 못했습니다. templateId={}", command.templateId)
        }
    }

    private fun issueInTransaction(command: IssueFirstComeCommand): FirstComeIssueResult? {
        val existing = firstComeIssueResultRepository.find(templateId = command.templateId, userId = command.userId)
        if (existing != null) {
            return existing
        }
        val now = clock.instant()
        val issueKey = issueKeyOf(userId = command.userId, templateId = command.templateId)
        if (!templateRepository.incrementIssuedCount(command.templateId)) {
            log.warn(
                "first-come over limit at DB t={} u={} (gate let more in than the limit)",
                command.templateId,
                command.userId,
            )
            firstComeIssueResultRepository.decide(
                templateId = command.templateId,
                userId = command.userId,
                status = FirstComeIssueResultStatus.REJECTED,
                userCouponId = null,
                decidedAt = now,
            )
            // 한도 확인을 기다리는 동안 같은 요청의 발급이 먼저 커밋됐을 수 있습니다.
            return null
        }
        val template = templateRepository.find(command.templateId)
        val userCouponId =
            userCouponRepository.insert(
                userId = command.userId,
                templateId = command.templateId,
                expiresAt = template.expiresAt(now),
                source = CouponSource.ISSUE,
                issueKey = issueKey,
                sourceUsageId = null,
                now = now,
            )
        firstComeIssueResultRepository.decide(
            templateId = command.templateId,
            userId = command.userId,
            status = FirstComeIssueResultStatus.ISSUED,
            userCouponId = userCouponId,
            decidedAt = now,
        )
        return FirstComeIssueResult(status = FirstComeIssueResultStatus.ISSUED, userCouponId = userCouponId)
    }
}
