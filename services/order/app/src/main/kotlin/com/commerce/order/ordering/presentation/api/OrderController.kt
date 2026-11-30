package com.commerce.order.ordering.presentation.api

import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import com.commerce.order.ordering.application.GetOrderService
import com.commerce.order.ordering.application.ListOrdersService
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.order.ordering.application.exception.InvalidOrderListQueryException
import com.commerce.order.ordering.presentation.api.dto.ListOrdersParams
import com.commerce.order.ordering.presentation.api.dto.OrderListResponse
import com.commerce.order.ordering.presentation.api.dto.OrderResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.validation.BindingResult
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class OrderController(private val getOrderService: GetOrderService, private val listOrdersService: ListOrdersService) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Operation(summary = "내 주문 목록")
    @GetMapping("/api/v1/orders")
    fun list(
        @CurrentUserId userId: Long,
        @Valid params: ListOrdersParams,
        bindingResult: BindingResult,
    ): ResponseEntity<OrderListResponse> {
        if (bindingResult.hasErrors()) {
            log.info(
                "list-orders rejected: userId={} invalidFields={}",
                userId,
                bindingResult.fieldErrors
                    .map { fieldError -> fieldError.field },
            )
            throw InvalidOrderListQueryException()
        }
        val query = params.toQuery(userId)
        val result = listOrdersService(query)
        val response = OrderListResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "주문 상세 조회")
    @GetMapping("/api/v1/orders/{orderId}")
    fun order(@CurrentUserId userId: Long, @PathVariable orderId: Long): ResponseEntity<OrderResponse> {
        val query = OrderQuery(
            orderId = orderId,
            userId = userId,
        )
        val result = getOrderService(query)
        val response = OrderResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
