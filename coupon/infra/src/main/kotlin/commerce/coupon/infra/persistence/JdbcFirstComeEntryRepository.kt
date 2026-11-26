package commerce.coupon.infra.persistence

import commerce.coupon.application.FirstComeEntryRepository
import commerce.coupon.application.FirstComeResult
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcFirstComeEntryRepository(private val db: JdbcClient) : FirstComeEntryRepository {
    /** 같은 요청이 다시 와도 마지막 판정으로 덮어씀(재전달 멱등) */
    override fun record(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant) {
        db.sql(
            """INSERT INTO first_come_entries(template_id, user_id, status, user_coupon_id, decided_at) VALUES (?, ?, ?, ?, ?)
               ON DUPLICATE KEY UPDATE status = VALUES(status), user_coupon_id = VALUES(user_coupon_id), decided_at = VALUES(decided_at)""",
        ).params(templateId, userId, status, userCouponId, now.ts()).update()
    }

    override fun find(templateId: Long, userId: Long): FirstComeResult? =
        db.sql("SELECT status, user_coupon_id FROM first_come_entries WHERE template_id = ? AND user_id = ?").params(templateId, userId)
            .query { rs, _ -> FirstComeResult(rs.getString(1), rs.getObject(2)?.let { (it as Number).toLong() }) }.optional().orElse(null)
}
