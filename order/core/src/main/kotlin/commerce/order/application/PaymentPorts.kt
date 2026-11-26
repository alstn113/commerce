package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.OurPayment
import java.time.Instant

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.

data class Attempt(val id: String, val orderId: Long, val status: AttemptStatus, val userCouponId: Long?, val usageId: String?, val discount: Long, val amount: Long?)
data class StuckAttempt(val id: String, val paymentKey: String, val amount: Long, val createdAt: Instant)

interface PaymentAttemptRepository {
    fun create(id: String, orderId: Long, userCouponId: Long?, usageId: String?, now: Instant)
    fun openAttempts(orderId: Long): List<Attempt>
    fun attemptsOf(orderId: Long, statuses: Set<AttemptStatus>): List<Attempt>
    fun lock(id: String): Attempt?
    fun find(id: String): Attempt?
    /** from 상태일 때만 to로. 두 경로가 겹쳐도 한쪽만 true(해제를 두 번 쓰지 않게). */
    fun move(id: String, from: Set<AttemptStatus>, to: AttemptStatus, now: Instant): Boolean
    fun ready(id: String, discount: Long, amount: Long, now: Instant): Boolean
    fun startPaying(id: String, paymentKey: String, now: Instant)
    fun paymentKeyOf(id: String): String?
    /** 결론이 안 난 시도 중 오래 손대지 않은 것부터 최대 200건. */
    fun stuck(updatedBefore: Instant): List<StuckAttempt>
    fun touch(id: String, now: Instant)
    fun moveByUsage(usageId: String, from: AttemptStatus, to: AttemptStatus, now: Instant)
    /** from 상태일 때만 APPROVED + 승인 시각 기록(대사가 "우리가 승인을 기록함"을 판단하는 기준) */
    fun approve(id: String, from: AttemptStatus, now: Instant): Boolean

    // ---- 대사용 장부 ----
    fun ledger(id: String): OurPayment?
    /** 여러 건을 한 번에(대사 후보마다 쿼리하지 않게). 없는 ID는 빠집니다. */
    fun ledgers(ids: Collection<String>): Map<String, OurPayment>
    fun approvedBetween(from: Instant, to: Instant): List<String>
    fun canceledBetween(from: Instant, to: Instant): List<String>
    /** 그날(구간) 이 시도의 순매출: 그날 승인했으면 승인액, 그날 취소한 실결제액을 뺌 */
    fun netBetween(id: String, from: Instant, to: Instant): Long
}
