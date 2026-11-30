package com.commerce.order.ordering.infra.persistence.repository

import com.commerce.order.ordering.infra.persistence.entity.OrderItemEntity
import org.springframework.data.jpa.repository.JpaRepository

interface OrderItemJpaRepository : JpaRepository<OrderItemEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderItemEntity>
}
