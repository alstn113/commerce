package commerce.coupon.usage.infra.persistence

import commerce.coupon.common.infra.persistence.ts
import commerce.coupon.usage.application.dto.CommandRecord
import commerce.coupon.usage.application.dto.StoredUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.port.CommandLogRepository
import commerce.coupon.usage.domain.UsageStatus
import commerce.coupon.usage.infra.persistence.dto.StoredUsageReplyBody
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcCommandLogRepository(private val db: JdbcClient, private val json: tools.jackson.databind.ObjectMapper) : CommandLogRepository {
    override fun find(usageId: String, seq: Int): StoredUsageCommand? =
        db.sql("SELECT request_hash, response_status, response_body FROM coupon_usage_commands WHERE usage_id = ? AND seq = ?")
            .params(usageId, seq).query { rs, _ ->
                val result = json.readValue(rs.getString(3), StoredUsageReplyBody::class.java).toResult()
                check(StoredUsageReplyBody.responseStatusOf(result.outcome) == rs.getInt(2)) { "stored status mismatch $usageId/$seq" }
                StoredUsageCommand(rs.getString(1), result)
            }.optional().orElse(null)

    override fun save(usageId: String, seq: Int, command: String, requestHash: String, result: UsageCommandResult, now: Instant) {
        val code = StoredUsageReplyBody.responseStatusOf(result.outcome)
        val body = StoredUsageReplyBody.from(result)
        db.sql(
            """INSERT INTO coupon_usage_commands(usage_id, seq, command, request_hash, response_status, response_body, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(usageId, seq, command, requestHash, code, json.writeValueAsString(body), now.ts()).update()
    }

    override fun list(usageId: String): List<CommandRecord> =
        db.sql("SELECT seq, command, response_status FROM coupon_usage_commands WHERE usage_id = ? ORDER BY seq").param(usageId)
            .query { rs, _ -> CommandRecord(rs.getInt(1), rs.getString(2), rs.getInt(3)) }.list()

    override fun purgeClosed(before: Instant, limit: Int): Int {
        val ids = db.sql(
            """SELECT u.usage_id FROM coupon_usages u
               WHERE u.status IN (:closed) AND u.updated_at < :before
                 AND EXISTS (SELECT 1 FROM coupon_usage_commands c WHERE c.usage_id = u.usage_id)
               LIMIT :limit""",
        ).param("closed", UsageStatus.entries.filter { it.closed }.map { it.name }).param("before", before.ts()).param("limit", limit)
            .query(String::class.java).list()
        if (ids.isEmpty()) return 0
        db.sql("DELETE FROM coupon_usage_commands WHERE usage_id IN (:ids)").param("ids", ids).update()
        return ids.size
    }
}
