package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.ListOrdersQuery
import com.daon.commerce.order.ordering.application.dto.OrderListItemResult
import com.daon.commerce.order.ordering.application.dto.OrderPageResult
import com.daon.commerce.order.ordering.application.exception.OrderListTimeoutException
import com.daon.commerce.order.ordering.application.port.OrderRepository
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Service

@Service
class ListOrdersService(private val orderRepository: OrderRepository) {
    operator fun invoke(query: ListOrdersQuery): OrderPageResult {
        val found = findPage(query)
        return OrderPageResult.from(
            found = found,
            size = query.size,
        )
    }

    private fun findPage(query: ListOrdersQuery): List<OrderListItemResult> {
        try {
            return orderRepository.findPage(
                userId = query.userId,
                before = query.before,
                status = query.status,
                limit = query.size + 1,
            )
        } catch (exception: QueryTimeoutException) {
            throw OrderListTimeoutException(exception)
        }
    }
}
