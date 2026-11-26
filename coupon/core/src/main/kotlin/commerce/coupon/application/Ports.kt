package commerce.coupon.application

import commerce.coupon.domain.CouponTemplate
import commerce.coupon.domain.CouponUsage
import commerce.coupon.domain.DiscountPolicy
import commerce.coupon.domain.UserCouponStatus
import commerce.coupon.domain.UsageStatus
import java.time.Instant

interface TemplateRepository {
    fun create(name: String, policy: DiscountPolicy, maxIssueCount: Int, validDays: Int, firstCome: Boolean, createdAt: Instant, waitingRoom: Boolean = false): Long
    /** 한도 안일 때만 발급 수 +1(선착순 발급 소비자용, DB가 최종 판정). 넘으면 false. */
    fun tryIncrementIssueCount(templateId: Long): Boolean
    /** 아직 끝나지 않은 선착순 이벤트(만든 시각 + 유효기간 + 하루 전) */
    fun openFirstComeEvents(now: Instant): List<FirstComeEvent>
    /** 잠그지 않고 읽은 발급 수(잠금 전 거르기용). 없으면 null. */
    fun issueCount(templateId: Long): Int?
    /** 통계 행을 잠그고 발급 수를 읽습니다(49: 발급의 핫로우). 없으면 null. */
    fun lockIssueCount(templateId: Long): Int?
    fun find(templateId: Long): CouponTemplate
    fun incrementIssueCount(templateId: Long)
}

data class ReservableCoupon(val userId: Long, val expiresAt: Instant, val policy: DiscountPolicy)
data class CouponOwner(val userId: Long, val templateId: Long, val expiresAt: Instant)
data class UserCouponView(val id: Long, val templateId: Long, val status: UserCouponStatus, val holderAttemptId: String?, val expiresAt: Instant, val source: String)

interface UserCouponRepository {
    fun findIdByIssueKey(issueKey: String): Long?
    fun insert(userId: Long, templateId: Long, expiresAt: Instant, source: String, issueKey: String?, sourceUsageId: String?, now: Instant): Long
    fun findReservable(userCouponId: Long): ReservableCoupon?
    /** ISSUED이고 만료 전일 때만 이 시도가 쥡니다. 경쟁하면 한쪽만 true. */
    fun tryReserve(userCouponId: Long, userId: Long, attemptId: String, now: Instant): Boolean
    fun status(userCouponId: Long): Pair<UserCouponStatus, String?>
    /** 이 시도가 from 상태로 쥐고 있을 때만 to로. */
    fun move(userCouponId: Long, attemptId: String, from: UserCouponStatus, to: UserCouponStatus): Boolean
    fun lockOwner(userCouponId: Long): CouponOwner
    fun listByUser(userId: Long): List<UserCouponView>
}

interface UsageRepository {
    /** 사용 건 행 잠금(모든 명령의 첫 단계). 없으면 null. */
    fun lock(usageId: String): CouponUsage?
    /** 같은 usage_id가 동시에 만들어지면 DuplicateKeyException. */
    fun insert(usageId: String, orderId: Long?, attemptId: String, userCouponId: Long, status: UsageStatus, discount: Long?, now: Instant)
    fun setStatus(usageId: String, status: UsageStatus, now: Instant)
    fun findByUsageOrAttempt(usageId: String?, attemptId: String?): List<CouponUsage>
}

data class StoredReply(val requestHash: String, val code: Int, val body: Map<String, Any?>)
data class CommandRecord(val seq: Int, val command: String, val code: Int)

interface CommandLogRepository {
    fun find(usageId: String, seq: Int): StoredReply?
    fun save(usageId: String, seq: Int, command: String, requestHash: String, code: Int, body: Map<String, Any?>, now: Instant)
    fun list(usageId: String): List<CommandRecord>
    /** 끝난 사용 건(closed) 중 before 이전에 끝난 것의 명령 기록을 최대 limit건(사용 건 단위) 지웁니다. 사용 건 행은 남깁니다. */
    fun purgeClosed(before: Instant, limit: Int): Int
}
