package com.commerce.coupon.issue.application

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.common.domain.CouponSource
import com.commerce.coupon.common.domain.CouponTemplate
import com.commerce.coupon.common.domain.issueKeyOf
import com.commerce.coupon.issue.application.dto.IssueCouponCommand
import com.commerce.coupon.issue.application.dto.IssuedCouponResult
import com.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import com.commerce.coupon.issue.application.exception.FirstComeIssueRequestRequiredException
import com.commerce.coupon.issue.application.exception.TemplateNotFoundException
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
        val unlockedIssuedCount =
            templateRepository.findIssuedCount(templateId) ?: throw TemplateNotFoundException(templateId)
        val template = templateRepository.find(templateId)
        if (template.firstCome) {
            throw FirstComeIssueRequestRequiredException(templateId)
        }
        if (unlockedIssuedCount >= template.maxIssueCount) {
            rejectUnlessIssuable(template = template, issuedCount = unlockedIssuedCount, issueKey = issueKey)
        }
        val lockedIssuedCount =
            templateRepository.lockIssuedCount(templateId) ?: throw TemplateNotFoundException(templateId)
        rejectUnlessIssuable(template = template, issuedCount = lockedIssuedCount, issueKey = issueKey)
        check(templateRepository.incrementIssuedCount(templateId))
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

    private fun rejectUnlessIssuable(template: CouponTemplate, issuedCount: Int, issueKey: String) {
        val existingCouponId = userCouponRepository.findIdByIssueKey(issueKey)
        if (existingCouponId != null) {
            throw CouponAlreadyIssuedException(existingCouponId)
        }
        if (issuedCount >= template.maxIssueCount) {
            throw CouponSoldOutException(template.id)
        }
    }
}
