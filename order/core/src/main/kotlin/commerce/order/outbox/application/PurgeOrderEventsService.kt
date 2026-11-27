package commerce.order.outbox.application

import commerce.order.outbox.application.port.OrderEventRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/** 오래된 발행 완료 행 정리. 쌓이면 집기 쿼리가 훑을 행이 계속 늘어납니다. */
@Service
class PurgeOrderEventsService(private val events: OrderEventRepository, private val clock: Clock) {
    operator fun invoke(olderThan: Duration = Duration.ofDays(7)) = events.purgePublished(clock.instant().minus(olderThan))
}
