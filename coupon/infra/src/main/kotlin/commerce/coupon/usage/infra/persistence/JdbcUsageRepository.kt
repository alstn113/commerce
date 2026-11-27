package commerce.coupon.usage.infra.persistence

import commerce.coupon.common.infra.persistence.ts
import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CouponUsage
import commerce.coupon.usage.domain.UsageStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcUsageRepository(private val db: JdbcClient) : UsageRepository {
    private val columns = "usage_id, payment_attempt_id, user_coupon_id, status, discount_amount"
    private fun map(rs: java.sql.ResultSet) =
        CouponUsage(rs.getString(1), rs.getString(2), rs.getLong(3), UsageStatus.valueOf(rs.getString(4)), rs.getObject(5)?.let { (it as Number).toLong() })

    override fun lock(usageId: String): CouponUsage? =
        db.sql("SELECT $columns FROM coupon_usages WHERE usage_id = ? FOR UPDATE").param(usageId).query { rs, _ -> map(rs) }.optional().orElse(null)

    override fun insert(usageId: String, orderId: Long?, attemptId: String, userCouponId: Long, status: UsageStatus, discount: Long?, now: Instant) {
        db.sql(
            """INSERT INTO coupon_usages(usage_id, order_id, payment_attempt_id, user_coupon_id, status, discount_amount, updated_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(listOf(usageId, orderId, attemptId, userCouponId, status.name, discount, now.ts())).update()
    }

    override fun setStatus(usageId: String, status: UsageStatus, now: Instant) {
        db.sql("UPDATE coupon_usages SET status = ?, updated_at = ? WHERE usage_id = ?").params(status.name, now.ts(), usageId).update()
    }

    override fun findByUsageOrAttempt(usageId: String?, attemptId: String?): List<CouponUsage> =
        db.sql("SELECT $columns FROM coupon_usages WHERE usage_id = ? OR payment_attempt_id = ?").params(listOf(usageId, attemptId))
            .query { rs, _ -> map(rs) }.list()
}
