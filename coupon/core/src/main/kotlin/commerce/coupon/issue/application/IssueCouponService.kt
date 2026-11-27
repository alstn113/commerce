package commerce.coupon.issue.application

import commerce.coupon.common.application.exception.CouponSoldOutException
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.issueKeyOf
import commerce.coupon.issue.application.dto.IssuedCouponResult
import commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import commerce.coupon.issue.application.exception.FirstComeEntryRequiredException
import commerce.coupon.issue.application.exception.TemplateNotFoundException
import commerce.coupon.issue.domain.service.CouponIssuePolicy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 49의 발급: 통계 행을 잠근 뒤 기존 발급 → 잔량 순으로 판정합니다.
 * 같은 템플릿의 발급은 이 잠금 아래에서 한 줄로 서므로, 기존 발급 확인과 수량 판정이 경쟁하지 않습니다.
 * UNIQUE(issue_key)는 잠금 규칙이 깨졌을 때의 마지막 방어선입니다.
 */
@Service
class IssueCouponService(private val templates: TemplateRepository, private val coupons: UserCouponRepository, private val clock: Clock) {
    @Transactional
    operator fun invoke(templateId: Long, userId: Long): IssuedCouponResult {
        val issueKey = issueKeyOf(userId, templateId)
        // 잠금 전 거르기: 발급 수는 늘기만 하고 발급된 쿠폰은 지워지지 않으므로, 잠그지 않고 읽어도 "매진·이미 발급"은 틀리지 않습니다.
        // 매진 뒤 몰린 요청이 통계 행 잠금 줄에 서서 커넥션을 쥐지 않게 합니다.
        val seen = templates.issueCount(templateId) ?: throw TemplateNotFoundException(templateId)
        val template = templates.find(templateId)
        rejectUnlessIssuable(templateId, CouponIssuePolicy.decide(template, seen, coupons.findIdByIssueKey(issueKey)))

        val issued = templates.lockIssueCount(templateId)!!
        val now = clock.instant() // 잠금을 얻은 뒤 읽습니다(49 §4-2 "알려진 차이"를 여기서는 처음부터 피함)
        rejectUnlessIssuable(templateId, CouponIssuePolicy.decide(template, issued, coupons.findIdByIssueKey(issueKey)))
        templates.incrementIssueCount(templateId)
        val expiresAt = template.expiresAt(now)
        val id = coupons.insert(userId, templateId, expiresAt, "ISSUE", issueKey, null, now)
        return IssuedCouponResult(id, expiresAt)
    }

    private fun rejectUnlessIssuable(templateId: Long, decision: CouponIssuePolicy.Decision) {
        when (decision) {
            CouponIssuePolicy.Decision.Issue -> Unit
            CouponIssuePolicy.Decision.FirstComeOnly -> throw FirstComeEntryRequiredException(templateId)
            is CouponIssuePolicy.Decision.AlreadyIssued -> throw CouponAlreadyIssuedException(decision.userCouponId)
            CouponIssuePolicy.Decision.SoldOut -> throw CouponSoldOutException(templateId)
        }
    }
}
