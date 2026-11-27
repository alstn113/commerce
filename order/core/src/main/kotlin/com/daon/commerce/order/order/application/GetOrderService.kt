package com.daon.commerce.order.order.application

import com.daon.commerce.order.order.application.dto.OrderQuery
import com.daon.commerce.order.order.application.dto.OrderResult
import com.daon.commerce.order.order.application.exception.OrderNotFoundException
import com.daon.commerce.order.order.application.port.OrderRepository
import org.springframework.stereotype.Service

@Service
class GetOrderService(private val orderRepository: OrderRepository) {
    operator fun invoke(query: OrderQuery): OrderResult {
        val order = orderRepository.findResult(query.orderId) ?: throw OrderNotFoundException()
        if (query.userId != null && order.userId != query.userId) {
            throw OrderNotFoundException()
        }
        return order
    }
}
