package commerce.order.outbox.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.dto.OrderEvent
import commerce.order.outbox.application.port.OrderEventRepository
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

@Component
class OrderEventRecorder(
    private val orderEventRepository: OrderEventRepository,
    private val orderRepository: OrderRepository,
    private val clock: Clock,
) {
    fun record(
        orderId: Long,
        type: String,
        data: Map<String, Any?> = emptyMap(),
    ) {
        orderEventRepository.record(
            OrderEvent(
                eventId = UUID.randomUUID().toString(),
                type = type,
                orderId = orderId,
                userId = orderRepository.userIdOf(orderId),
                occurredAt = clock.instant(),
                data = data,
            ),
        )
    }
}
