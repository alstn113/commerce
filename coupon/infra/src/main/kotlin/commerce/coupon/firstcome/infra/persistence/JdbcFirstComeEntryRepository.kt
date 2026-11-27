package commerce.coupon.firstcome.infra.persistence

import commerce.coupon.common.infra.persistence.ts
import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcFirstComeEntryRepository(private val db: JdbcClient) : FirstComeEntryRepository {
    override fun accept(templateId: Long, userId: Long, at: Instant) {
        // 첫 재발행은 접수 1분 뒤(그 전에 정상 발행이 처리될 시간)
        db.sql("INSERT IGNORE INTO first_come_entries(template_id, user_id, status, accepted_at, next_attempt_at) VALUES (?, ?, 'ACCEPTED', ?, ?)")
            .params(templateId, userId, at.ts(), at.plusSeconds(60).ts()).update()
    }

    /** ISSUED는 뒤집지 않음. MySQL은 ON DUPLICATE의 대입을 왼쪽부터 하므로 status를 마지막에 바꿈. */
    override fun decide(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant) {
        db.sql(
            """INSERT INTO first_come_entries(template_id, user_id, status, user_coupon_id, decided_at) VALUES (?, ?, ?, ?, ?)
               ON DUPLICATE KEY UPDATE
                 user_coupon_id = IF(status = 'ISSUED', user_coupon_id, VALUES(user_coupon_id)),
                 decided_at = IF(status = 'ISSUED', decided_at, VALUES(decided_at)),
                 status = IF(status = 'ISSUED', status, VALUES(status))""",
        ).params(listOf(templateId, userId, status, userCouponId, now.ts())).update()
    }

    override fun find(templateId: Long, userId: Long): FirstComeResult? =
        db.sql("SELECT status, user_coupon_id FROM first_come_entries WHERE template_id = ? AND user_id = ?").params(templateId, userId)
            .query { rs, _ -> FirstComeResult(rs.getString(1), rs.getObject(2)?.let { (it as Number).toLong() }) }.optional().orElse(null)

    override fun dueForRepublish(now: Instant, limit: Int): List<IssueFirstComeCommand> =
        db.sql("SELECT template_id, user_id, accepted_at FROM first_come_entries WHERE status = 'ACCEPTED' AND next_attempt_at <= ? ORDER BY next_attempt_at LIMIT ?")
            .params(now.ts(), limit).query { rs, _ -> IssueFirstComeCommand(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant()) }.list()

    /** 다음 시도 = now + 2^횟수 분(최대 30분) */
    override fun markRepublished(templateId: Long, userId: Long, next: Instant): Int {
        db.sql(
            """UPDATE first_come_entries SET republish_count = republish_count + 1,
                 next_attempt_at = DATE_ADD(?, INTERVAL LEAST(POW(2, LEAST(republish_count, 5)), 30) MINUTE)
               WHERE template_id = ? AND user_id = ? AND status = 'ACCEPTED'""",
        ).params(next.ts(), templateId, userId).update()
        return db.sql("SELECT republish_count FROM first_come_entries WHERE template_id = ? AND user_id = ?").params(templateId, userId)
            .query(Int::class.java).optional().orElse(0)
    }

    override fun takenUsers(templateId: Long): List<Long> =
        db.sql("SELECT user_id FROM first_come_entries WHERE template_id = ? AND status IN ('ACCEPTED', 'ISSUED')").param(templateId).query(Long::class.java).list().filterNotNull()
}
