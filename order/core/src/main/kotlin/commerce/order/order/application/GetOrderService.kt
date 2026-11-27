package commerce.order.order.application

import commerce.order.order.application.dto.OrderView
import commerce.order.order.application.exception.OrderNotFoundException
import commerce.order.order.application.port.OrderRepository
import org.springframework.stereotype.Service

@Service
class GetOrderService(private val orders: OrderRepository) {
    /** @param userId 사용자 요청이면 주인만 봅니다(남의 주문은 없는 것처럼 404). null은 내부 조회(운영·테스트). */
    operator fun invoke(orderId: Long, userId: Long? = null): OrderView =
        orders.view(orderId)?.takeIf { userId == null || it.userId == userId } ?: throw OrderNotFoundException()
}
