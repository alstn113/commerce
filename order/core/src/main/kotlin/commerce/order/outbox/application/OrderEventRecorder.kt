package commerce.order.outbox.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.dto.OrderEvent
import commerce.order.outbox.application.port.OrderEventRepository
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

/** 주문 사건 기록. 상태를 바꾸는 트랜잭션 안에서 부릅니다(상태 변경과 사건이 함께 커밋되거나 함께 사라짐). */
@Component
class OrderEventRecorder(private val events: OrderEventRepository, private val orders: OrderRepository, private val clock: Clock) {
    fun record(orderId: Long, type: String, data: Map<String, Any?> = emptyMap()) {
        events.record(OrderEvent(UUID.randomUUID().toString(), type, orderId, orders.userIdOf(orderId), clock.instant(), data))
    }
}
