package com.daon.commerce.order.ordering.presentation.api

import com.daon.commerce.order.common.presentation.api.CurrentUserId
import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.ordering.application.GetOrderService
import com.daon.commerce.order.ordering.application.PlaceOrderService
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.presentation.api.dto.OrderResponse
import com.daon.commerce.order.ordering.presentation.api.dto.PlacedOrderResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class OrderController(
    private val placeOrderService: PlaceOrderService,
    private val getOrderService: GetOrderService,
) {
    @PostMapping("/orders")
    fun place(@CurrentUserId userId: Long): PlacedOrderResponse {
        return PlacedOrderResponse(placeOrderService(PlaceOrderCommand(userId)))
    }

    @GetMapping("/orders/{orderId}")
    fun order(
        @CurrentUserId userId: Long,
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
