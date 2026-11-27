package commerce.order.cancel.application.port

import commerce.order.cancel.application.dto.PgCancelRequest
import java.time.Instant

interface PgCancelRequestRepository {
    /** 처음이면 저장하고 그대로, 이미 있으면 저장된 요청(첫 금액·사유·시각)을 돌려줍니다. */
    fun recordIfAbsent(r: PgCancelRequest): PgCancelRequest
    fun markDone(key: String, now: Instant)
}
