package commerce.order.cancel.application.port

import commerce.order.cancel.application.dto.PgCancelRequest
import java.time.Instant

interface PgCancelRequestRepository {
    fun recordIfAbsent(request: PgCancelRequest): PgCancelRequest

    fun markDone(
        key: String,
        now: Instant,
    )
}
