package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.ListOrdersQuery
import com.daon.commerce.order.ordering.application.dto.OrderPageResult
import com.daon.commerce.order.ordering.application.port.OrderRepository
import org.springframework.stereotype.Service

@Service
class ListOrdersService(private val orderRepository: OrderRepository) {
    operator fun invoke(query: ListOrdersQuery): OrderPageResult {
        val found = orderRepository.findPage(
            userId = query.userId,
            before = query.before,
            status = query.status,
            limit = query.size + 1,
        )
        return OrderPageResult.from(
            found = found,
            size = query.size,
        )
    }
}
