package commerce.coupon.infra.persistence

import commerce.coupon.application.FirstComeEntryRepository
import commerce.coupon.application.FirstComeResult
import commerce.coupon.application.IssueRequest
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcFirstComeEntryRepository(private val db: JdbcClient) : FirstComeEntryRepository {
    override fun accept(templateId: Long, userId: Long, at: Instant) {
        db.sql("INSERT IGNORE INTO first_come_entries(template_id, user_id, status, accepted_at) VALUES (?, ?, 'ACCEPTED', ?)")
            .params(templateId, userId, at.ts()).update()
    }

    /** ISSUED는 뒤집지 않음. MySQL은 ON DUPLICATE의 대입을 왼쪽부터 하므로 status를 마지막에 바꿈. */
    override fun decide(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant) {
        db.sql(
            """INSERT INTO first_come_entries(template_id, user_id, status, user_coupon_id, decided_at) VALUES (?, ?, ?, ?, ?)
               ON DUPLICATE KEY UPDATE
                 user_coupon_id = IF(status = 'ISSUED', user_coupon_id, VALUES(user_coupon_id)),
                 decided_at = IF(status = 'ISSUED', decided_at, VALUES(decided_at)),
                 status = IF(status = 'ISSUED', status, VALUES(status))""",
        ).params(templateId, userId, status, userCouponId, now.ts()).update()
    }

    override fun find(templateId: Long, userId: Long): FirstComeResult? =
        db.sql("SELECT status, user_coupon_id FROM first_come_entries WHERE template_id = ? AND user_id = ?").params(templateId, userId)
            .query { rs, _ -> FirstComeResult(rs.getString(1), rs.getObject(2)?.let { (it as Number).toLong() }) }.optional().orElse(null)

    override fun acceptedBefore(before: Instant, limit: Int): List<IssueRequest> =
        db.sql("SELECT template_id, user_id, accepted_at FROM first_come_entries WHERE status = 'ACCEPTED' AND accepted_at < ? ORDER BY accepted_at LIMIT ?")
            .params(before.ts(), limit).query { rs, _ -> IssueRequest(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant()) }.list()
}
