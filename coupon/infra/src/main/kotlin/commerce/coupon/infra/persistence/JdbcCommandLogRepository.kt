package commerce.coupon.infra.persistence

import commerce.coupon.application.CommandLogRepository
import commerce.coupon.application.CommandRecord
import commerce.coupon.application.StoredReply
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcCommandLogRepository(private val db: JdbcClient, private val json: com.fasterxml.jackson.databind.ObjectMapper) : CommandLogRepository {
    @Suppress("UNCHECKED_CAST")
    override fun find(usageId: String, seq: Int): StoredReply? =
        db.sql("SELECT request_hash, response_status, response_body FROM coupon_usage_commands WHERE usage_id = ? AND seq = ?")
            .params(usageId, seq).query { rs, _ ->
                StoredReply(rs.getString(1), rs.getInt(2), json.readValue(rs.getString(3), Map::class.java) as Map<String, Any?>)
            }.optional().orElse(null)

    override fun save(usageId: String, seq: Int, command: String, requestHash: String, code: Int, body: Map<String, Any?>, now: Instant) {
        db.sql(
            """INSERT INTO coupon_usage_commands(usage_id, seq, command, request_hash, response_status, response_body, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(usageId, seq, command, requestHash, code, json.writeValueAsString(body), now.ts()).update()
    }

    override fun list(usageId: String): List<CommandRecord> =
        db.sql("SELECT seq, command, response_status FROM coupon_usage_commands WHERE usage_id = ? ORDER BY seq").param(usageId)
            .query { rs, _ -> CommandRecord(rs.getInt(1), rs.getString(2), rs.getInt(3)) }.list()
}
