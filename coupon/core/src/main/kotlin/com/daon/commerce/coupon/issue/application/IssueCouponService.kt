package com.daon.commerce.coupon.issue.application

import com.daon.commerce.coupon.common.application.exception.CouponSoldOutException
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.CouponTemplate
import com.daon.commerce.coupon.common.domain.issueKeyOf
import com.daon.commerce.coupon.issue.application.dto.IssueCouponCommand
import com.daon.commerce.coupon.issue.application.dto.IssuedCouponResult
import com.daon.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import com.daon.commerce.coupon.issue.application.exception.FirstComeEntryRequiredException
import com.daon.commerce.coupon.issue.application.exception.TemplateNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class IssueCouponService(
    private val templateRepository: TemplateRepository,
    private val userCouponRepository: UserCouponRepository,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: IssueCouponCommand): IssuedCouponResult {
        val templateId = command.templateId
        val issueKey = issueKeyOf(userId = command.userId, templateId = templateId)
        val unlockedIssueCount =
            templateRepository.findIssueCount(templateId) ?: throw TemplateNotFoundException(templateId)
        val template = templateRepository.find(templateId)
        if (template.firstCome) {
            throw FirstComeEntryRequiredException(templateId)
        }
        if (unlockedIssueCount >= template.maxIssueCount) {
            rejectUnlessIssuable(template = template, issueCount = unlockedIssueCount, issueKey = issueKey)
        }
        val lockedIssueCount =
            templateRepository.lockIssueCount(templateId) ?: throw TemplateNotFoundException(templateId)
        rejectUnlessIssuable(template = template, issueCount = lockedIssueCount, issueKey = issueKey)
        check(templateRepository.incrementIssueCount(templateId))
        val now = clock.instant()
        val expiresAt = template.expiresAt(now)
        val userCouponId =
            userCouponRepository.insert(
                userId = command.userId,
                templateId = templateId,
                expiresAt = expiresAt,
                source = CouponSource.ISSUE,
                issueKey = issueKey,
                sourceUsageId = null,
                now = now,
            )
        return IssuedCouponResult(userCouponId = userCouponId, expiresAt = expiresAt)
    }

    private fun rejectUnlessIssuable(
        template: CouponTemplate,
        issueCount: Int,
        issueKey: String,
    ) {
        val existingCouponId = userCouponRepository.findIdByIssueKey(issueKey)
        if (existingCouponId != null) {
            throw CouponAlreadyIssuedException(existingCouponId)
        }
        if (issueCount >= template.maxIssueCount) {
            throw CouponSoldOutException(template.id)
        }
    }
}
