package commerce.coupon.usage.application.port

import commerce.coupon.usage.domain.CouponUsage
import commerce.coupon.usage.domain.UsageStatus
import java.time.Instant

interface UsageRepository {
    /** 사용 건 행 잠금(모든 명령의 첫 단계). 없으면 null. */
    fun lock(usageId: String): CouponUsage?
    /** 같은 usage_id가 동시에 만들어지면 DataIntegrityViolationException. */
    fun insert(usageId: String, orderId: Long?, attemptId: String, userCouponId: Long, status: UsageStatus, discount: Long?, now: Instant)
    fun setStatus(usageId: String, status: UsageStatus, now: Instant)
    fun findByUsageOrAttempt(usageId: String?, attemptId: String?): List<CouponUsage>
}
