package commerce.coupon.application

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Clock

/**
 * 명령 기록(51 §3-1): 같은 순번·같은 지문이면 저장된 응답, 같은 순번·다른 지문이면 422.
 * 네 유스케이스가 함께 쓰므로 Handler로 둡니다.
 */
@Component
class UsageCommandHandler(private val log: CommandLogRepository, private val json: ObjectMapper, private val clock: Clock) {

    fun hash(vararg parts: Any?): String =
        MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray()).joinToString("") { "%02x".format(it) }

    @Suppress("UNCHECKED_CAST")
    fun replay(usageId: String, seq: Int, hash: String): Reply? = log.find(usageId, seq)?.let {
        if (it.requestHash != hash) Reply.error(Reply.UNPROCESSABLE, "IDEMPOTENCY_MISMATCH")
        else Reply(it.code, json.readValue(it.body, Map::class.java) as Map<String, Any?> + ("replayed" to true))
    }

    fun record(usageId: String, seq: Int, command: String, hash: String, reply: Reply): Reply {
        log.save(usageId, seq, command, hash, reply.code, json.writeValueAsString(reply.body), clock.instant())
        return reply
    }
}
