package com.commerce.order.ordering.presentation.api

import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.ordering.application.GetOrderService
import com.commerce.order.ordering.application.ListOrdersService
import com.commerce.order.ordering.application.PlaceOrderService
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.order.ordering.application.exception.InvalidOrderListQueryException
import com.commerce.order.ordering.presentation.api.dto.ListOrdersParams
import com.commerce.order.ordering.presentation.api.dto.OrderListResponse
import com.commerce.order.ordering.presentation.api.dto.OrderResponse
import com.commerce.order.ordering.presentation.api.dto.PlaceOrderRequest
import com.commerce.order.ordering.presentation.api.dto.PlacedOrderResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.validation.BindingResult
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class OrderController(
    private val placeOrderService: PlaceOrderService,
    private val getOrderService: GetOrderService,
    private val listOrdersService: ListOrdersService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Operation(
        summary = "장바구니에서 고른 SKU로 주문 만들기",
        description = "skuIds의 중복은 하나로 셉니다. 고르지 않은 줄은 장바구니에 그대로 남습니다.",
    )
    @PostMapping("/api/v1/orders")
    fun place(@CurrentUserId userId: Long, @RequestBody request: PlaceOrderRequest): PlacedOrderResponse {
        val command = request.toCommand(userId)
        val orderId = placeOrderService(command)
        return PlacedOrderResponse(orderId)
    }

    @Operation(summary = "내 주문 목록")
    @GetMapping("/api/v1/orders")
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

    @Operation(summary = "주문 상세 조회")
    @GetMapping("/api/v1/orders/{orderId}")
    fun order(@CurrentUserId userId: Long, @PathVariable orderId: Long): OrderResponse {
        val query = OrderQuery(
            orderId = orderId,
            userId = userId,
        )
        val result = getOrderService(query)
        return OrderResponse.from(result)
    }
}
