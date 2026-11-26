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
    /** 선착순 이벤트 쿠폰이면 true: 응모(Redis) → 큐 → 발급 */
    val firstCome: Boolean = false,
    /** 선착순에 대기열(입장 제한)을 둘지: 토스급 유입처럼 응모 API를 바로 열면 Redis 키 하나가 못 받을 때 */
    val waitingRoom: Boolean = false,
)

@Service
class CreateTemplateService(private val templates: TemplateRepository, private val gate: FirstComeGatePort, private val clock: java.time.Clock) {
    @Transactional
    operator fun invoke(c: CreateTemplateCommand): Long {
        require(c.maxIssueCount > 0) { "maxIssueCount" }
        require(c.validDays > 0) { "validDays" }
        val id = templates.create(c.name, DiscountPolicy(c.discountType, c.discountValue, c.maxDiscount, c.minOrderAmount), c.maxIssueCount, c.validDays, c.firstCome, clock.instant(), c.firstCome && c.waitingRoom)
        // 선착순이면 응모 판정용 한도를 Redis에 엽니다(유효기간 + 하루 뒤 키가 사라짐). DB 커밋 뒤에: 롤백되면 열리지 않게.
        // 여기서 열기가 실패해도 복구 배치가 DB 기준으로 다시 엽니다(RepublishFirstComeService).
        if (c.firstCome) {
            val until = clock.instant().plus(java.time.Duration.ofDays(c.validDays + 1L))
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(object : org.springframework.transaction.support.TransactionSynchronization {
                override fun afterCommit() = gate.open(id, c.maxIssueCount, until, waitingRoom = c.waitingRoom)
            })
        }
        return id
    }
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
        val issueKey = issueKeyOf(userId, templateId)
        // 잠금 전 거르기: 발급 수는 늘기만 하고 발급된 쿠폰은 지워지지 않으므로, 잠그지 않고 읽어도 "매진·이미 발급"은 틀리지 않습니다.
        // 매진 뒤 몰린 요청이 통계 행 잠금 줄에 서서 커넥션을 쥐지 않게 합니다.
        val seen = templates.issueCount(templateId) ?: return Reply.error(Reply.NOT_FOUND, "TEMPLATE_NOT_FOUND")
        val t = templates.find(templateId)
        if (t.firstCome) return Reply.error(Reply.CONFLICT, "USE_FIRST_COME_ENTRY") // 선착순은 응모로만(동기 발급으로 우회 금지)
        coupons.findIdByIssueKey(issueKey)?.let { return Reply.error(Reply.CONFLICT, "ALREADY_ISSUED", "userCouponId" to it) }
        if (seen >= t.maxIssueCount) return Reply.error(Reply.CONFLICT, "SOLD_OUT")

        val issued = templates.lockIssueCount(templateId)!!
        val now = clock.instant() // 잠금을 얻은 뒤 읽습니다(49 §4-2 "알려진 차이"를 여기서는 처음부터 피함)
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
