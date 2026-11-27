package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.issueKeyOf
import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class IssueFirstComeService(
    private val templateRepository: TemplateRepository,
    private val userCouponRepository: UserCouponRepository,
    private val firstComeEntryRepository: FirstComeEntryRepository,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(command: IssueFirstComeCommand) {
        transactionTemplate.execute {
            issueInTransaction(command)
        }
    }

    private fun issueInTransaction(command: IssueFirstComeCommand) {
        val now = clock.instant()
        val issueKey = issueKeyOf(userId = command.userId, templateId = command.templateId)
        val existingCouponId = userCouponRepository.findIdByIssueKey(issueKey)
        if (existingCouponId != null) {
            firstComeEntryRepository.decide(
                templateId = command.templateId,
                userId = command.userId,
                status = FirstComeEntryStatus.ISSUED,
                userCouponId = existingCouponId,
                decidedAt = now,
            )
            return
        }
        if (!templateRepository.incrementIssueCount(command.templateId)) {
            log.warn(
                "first-come over limit at DB t={} u={} (gate let more in than the limit)",
                command.templateId,
                command.userId,
            )
            firstComeEntryRepository.decide(
                templateId = command.templateId,
                userId = command.userId,
                status = FirstComeEntryStatus.REJECTED,
                userCouponId = null,
                decidedAt = now,
            )
            return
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
        firstComeEntryRepository.decide(
            templateId = command.templateId,
            userId = command.userId,
            status = FirstComeEntryStatus.ISSUED,
            userCouponId = userCouponId,
            decidedAt = now,
        )
    }
}
