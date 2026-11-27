package commerce.coupon.firstcome.application

import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.issueKeyOf
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/**
 * 큐에서 받은 발급 요청을 DB에 반영. 키 = 템플릿이라 한 템플릿의 요청은 한 줄로 와서 통계 행 잠금 경합이 없습니다.
 * DB가 최종 판정: 한도 조건부 증가 + 1인 1장 UNIQUE. Redis가 장애로 값을 잃어 당첨자가 넘쳐도 여기서 막고 REJECTED로 남깁니다.
 * 같은 요청이 다시 와도(재전달·재발행) 이미 발급됐으면 그대로 ISSUED.
 */
@Service
class IssueFirstComeService(
    private val templates: TemplateRepository,
    private val coupons: UserCouponRepository,
    private val entries: FirstComeEntryRepository,
    private val tx: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(r: IssueFirstComeCommand) {
        tx.execute {
            val now = clock.instant()
            val key = issueKeyOf(r.userId, r.templateId)
            coupons.findIdByIssueKey(key)?.let { entries.decide(r.templateId, r.userId, "ISSUED", it, now); return@execute }
            if (!templates.tryIncrementIssueCount(r.templateId)) {
                log.warn("first-come over limit at DB t={} u={} (gate let more in than the limit)", r.templateId, r.userId)
                entries.decide(r.templateId, r.userId, "REJECTED", null, now)
                return@execute
            }
            val t = templates.find(r.templateId)
            val id = coupons.insert(r.userId, r.templateId, t.expiresAt(now), "ISSUE", key, null, now)
            entries.decide(r.templateId, r.userId, "ISSUED", id, now)
        }
    }
}
