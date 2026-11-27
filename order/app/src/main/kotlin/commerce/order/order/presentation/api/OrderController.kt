package commerce.order.order.presentation.api

import commerce.order.common.presentation.api.USER_HEADER
import commerce.order.order.application.GetOrderService
import commerce.order.order.application.PlaceOrderService
import commerce.order.order.application.dto.OrderQuery
import commerce.order.order.application.dto.PlaceOrderCommand
import commerce.order.order.presentation.api.dto.OrderResponse
import commerce.order.order.presentation.api.dto.PlacedOrderResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
class OrderController(
    private val placeOrderService: PlaceOrderService,
    private val getOrderService: GetOrderService,
) {
    @PostMapping("/orders")
    fun place(@RequestHeader(USER_HEADER) userId: Long): PlacedOrderResponse {
        return PlacedOrderResponse(placeOrderService(PlaceOrderCommand(userId)))
    }

    @GetMapping("/orders/{orderId}")
    fun order(
        @RequestHeader(USER_HEADER) userId: Long,
        @PathVariable orderId: Long,
    ): OrderResponse {
        val result = getOrderService(
            OrderQuery(
                orderId = orderId,
                userId = userId,
            ),
        )
        return OrderResponse.from(result)
    }
}
