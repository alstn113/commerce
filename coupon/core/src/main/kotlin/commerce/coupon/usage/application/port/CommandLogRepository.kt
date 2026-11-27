package commerce.coupon.usage.application.port

import commerce.coupon.usage.application.dto.CommandRecord
import commerce.coupon.usage.application.dto.StoredUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import java.time.Instant

interface CommandLogRepository {
    fun find(usageId: String, seq: Int): StoredUsageCommand?
    fun save(usageId: String, seq: Int, command: String, requestHash: String, result: UsageCommandResult, now: Instant)
    fun list(usageId: String): List<CommandRecord>
    /** 끝난 사용 건(closed) 중 before 이전에 끝난 것의 명령 기록을 최대 limit건(사용 건 단위) 지웁니다. 사용 건 행은 남깁니다. */
    fun purgeClosed(before: Instant, limit: Int): Int
}
