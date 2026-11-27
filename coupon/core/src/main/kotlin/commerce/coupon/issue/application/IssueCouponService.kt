package commerce.coupon.issue.application

import commerce.coupon.common.application.exception.CouponSoldOutException
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.issueKeyOf
import commerce.coupon.issue.application.dto.IssueCouponCommand
import commerce.coupon.issue.application.dto.IssuedCouponResult
import commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import commerce.coupon.issue.application.exception.FirstComeEntryRequiredException
import commerce.coupon.issue.application.exception.TemplateNotFoundException
import commerce.coupon.issue.domain.service.CouponIssuePolicy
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
        val userId = command.userId
        val issueKey = issueKeyOf(userId = userId, templateId = templateId)
        val unlockedIssueCount =
            templateRepository.issueCountWithoutLock(templateId) ?: throw TemplateNotFoundException(templateId)
        val template = templateRepository.find(templateId)
        rejectUnlessIssuable(
            templateId = templateId,
            decision =
            CouponIssuePolicy.decide(
                template = template,
                issueCount = unlockedIssueCount,
                existingCouponId = userCouponRepository.findIdByIssueKey(issueKey),
            ),
        )

        val lockedIssueCount =
            templateRepository.lockIssueCount(templateId) ?: throw TemplateNotFoundException(templateId)
        val now = clock.instant()
        rejectUnlessIssuable(
            templateId = templateId,
            decision =
            CouponIssuePolicy.decide(
                template = template,
                issueCount = lockedIssueCount,
                existingCouponId = userCouponRepository.findIdByIssueKey(issueKey),
            ),
        )
        templateRepository.incrementIssueCount(templateId)
        val expiresAt = template.expiresAt(now)
        val userCouponId =
            userCouponRepository.insert(
                userId = userId,
                templateId = templateId,
                expiresAt = expiresAt,
                source = ISSUE_SOURCE,
                issueKey = issueKey,
                sourceUsageId = null,
                now = now,
            )
        return IssuedCouponResult(userCouponId = userCouponId, expiresAt = expiresAt)
    }

    private fun rejectUnlessIssuable(
        templateId: Long,
        decision: CouponIssuePolicy.Decision,
    ) {
        when (decision) {
            CouponIssuePolicy.Decision.Issue -> {
                Unit
            }

            CouponIssuePolicy.Decision.FirstComeOnly -> {
                throw FirstComeEntryRequiredException(templateId)
            }

            is CouponIssuePolicy.Decision.AlreadyIssued -> {
                throw CouponAlreadyIssuedException(decision.userCouponId)
            }

            CouponIssuePolicy.Decision.SoldOut -> {
                throw CouponSoldOutException(templateId)
            }
        }
    }

    companion object {
        private const val ISSUE_SOURCE = "ISSUE"
    }
}
