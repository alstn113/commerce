package com.daon.commerce.order.ordering.presentation.api

import com.daon.commerce.order.common.presentation.api.CurrentUserId
import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.ordering.application.GetOrderService
import com.daon.commerce.order.ordering.application.ListOrdersService
import com.daon.commerce.order.ordering.application.PlaceOrderService
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.application.exception.InvalidOrderListQueryException
import com.daon.commerce.order.ordering.presentation.api.dto.ListOrdersParams
import com.daon.commerce.order.ordering.presentation.api.dto.OrderListResponse
import com.daon.commerce.order.ordering.presentation.api.dto.OrderResponse
import com.daon.commerce.order.ordering.presentation.api.dto.PlacedOrderResponse
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.validation.BindingResult
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class OrderController(
    private val placeOrderService: PlaceOrderService,
    private val getOrderService: GetOrderService,
    private val listOrdersService: ListOrdersService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @PostMapping("/orders")
    fun place(@CurrentUserId userId: Long): PlacedOrderResponse {
        val command = PlaceOrderCommand(userId)
        val orderId = placeOrderService(command)
        return PlacedOrderResponse(orderId)
    }

    @GetMapping("/orders")
    fun list(
        @CurrentUserId userId: Long,
        @Valid params: ListOrdersParams,
        bindingResult: BindingResult,
    ): OrderListResponse {
        if (bindingResult.hasErrors()) {
            log.info(
                "list-orders rejected: userId={} invalidFields={}",
                userId,
                bindingResult.fieldErrors.map { fieldError -> fieldError.field },
            )
            throw InvalidOrderListQueryException()
        }
        val query = params.toQuery(userId)
        val result = listOrdersService(query)
        return OrderListResponse.from(result)
    }

    @GetMapping("/orders/{orderId}")
    fun order(@CurrentUserId userId: Long, @PathVariable orderId: Long): OrderResponse {
        val query = OrderQuery(
            orderId = orderId,
            userId = userId,
        )
        val result = getOrderService(query)
        return OrderResponse.from(result)
    }
}
