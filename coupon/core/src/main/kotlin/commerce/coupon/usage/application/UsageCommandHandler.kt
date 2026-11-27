package commerce.coupon.usage.application

import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import commerce.coupon.usage.application.port.CommandLogRepository
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Clock

// 51 §3 처리 규칙. 모든 명령은 한 트랜잭션에서
// ① 사용 건 잠금 → ② 같은 순번 기록이 있으면 지문 비교(저장된 응답 / 422) → ③ 쿠폰 행 조건부 변경 + 사용 건 + 명령 기록 커밋.
// 잠금 순서는 어디서나 "사용 건 → 쿠폰"(반대로 잡는 곳이 있으면 데드락).

/**
 * 명령 기록(51 §3-1): 같은 순번·같은 지문이면 저장된 응답, 같은 순번·다른 지문이면 422.
 * 네 유스케이스가 함께 쓰므로 Handler로 둡니다.
 */
@Component
class UsageCommandHandler(private val log: CommandLogRepository, private val clock: Clock) {

    fun hash(vararg parts: Any?): String =
        MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray()).joinToString("") { "%02x".format(it) }

    fun replay(usageId: String, seq: Int, hash: String): UsageCommandResult? = log.find(usageId, seq)?.let {
        if (it.requestHash != hash) UsageCommandResult(UsageOutcome.IDEMPOTENCY_MISMATCH)
        else it.result.copy(replayed = true)
    }

    fun record(usageId: String, seq: Int, command: String, hash: String, result: UsageCommandResult): UsageCommandResult {
        log.save(usageId, seq, command, hash, result, clock.instant())
        return result
    }
}
