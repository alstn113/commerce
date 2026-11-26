package commerce.coupon.application

import commerce.coupon.domain.DiscountPolicy
import commerce.coupon.domain.displayStatus
import commerce.coupon.domain.issueKeyOf
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

data class CreateTemplateCommand(
    val name: String, val discountType: String, val discountValue: Long, val maxDiscount: Long? = null,
    val minOrderAmount: Long, val maxIssueCount: Int, val validDays: Int,
)

@Service
class CreateTemplateService(private val templates: TemplateRepository) {
    @Transactional
    operator fun invoke(c: CreateTemplateCommand): Long =
        templates.create(c.name, DiscountPolicy(c.discountType, c.discountValue, c.maxDiscount, c.minOrderAmount), c.maxIssueCount, c.validDays)
}

/**
 * 49의 발급: 통계 행을 잠근 뒤 기존 발급 → 잔량 순으로 판정합니다.
 * 같은 템플릿의 발급은 이 잠금 아래에서 한 줄로 서므로, 기존 발급 확인과 수량 판정이 경쟁하지 않습니다.
 * UNIQUE(issue_key)는 잠금 규칙이 깨졌을 때의 마지막 방어선입니다.
 */
@Service
class IssueCouponService(private val templates: TemplateRepository, private val coupons: UserCouponRepository, private val clock: Clock) {
    @Transactional
    operator fun invoke(templateId: Long, userId: Long): Reply {
        val issued = templates.lockIssueCount(templateId) ?: return Reply.error(Reply.NOT_FOUND, "TEMPLATE_NOT_FOUND")
        val now = clock.instant() // 잠금을 얻은 뒤 읽습니다(49 §4-2 "알려진 차이"를 여기서는 처음부터 피함)
        val t = templates.find(templateId)
        val issueKey = issueKeyOf(userId, templateId)
        coupons.findIdByIssueKey(issueKey)?.let { return Reply.error(Reply.CONFLICT, "ALREADY_ISSUED", "userCouponId" to it) }
        if (issued >= t.maxIssueCount) return Reply.error(Reply.CONFLICT, "SOLD_OUT")
        templates.incrementIssueCount(templateId)
        val expiresAt = t.expiresAt(now)
        val id = coupons.insert(userId, templateId, expiresAt, "ISSUE", issueKey, null, now)
        return Reply.ok("userCouponId" to id, "expiresAt" to expiresAt.toString())
    }
}

@Service
class GetUserCouponsService(private val coupons: UserCouponRepository, private val clock: Clock) {
    operator fun invoke(userId: Long): List<Map<String, Any?>> {
        val now = clock.instant()
        return coupons.listByUser(userId).map {
            mapOf(
                "userCouponId" to it.id, "templateId" to it.templateId, "status" to displayStatus(it.status, it.expiresAt, now),
                "holderAttemptId" to it.holderAttemptId, "expiresAt" to it.expiresAt.toString(), "source" to it.source,
            )
        }
    }
}
