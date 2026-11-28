package com.daon.commerce.order.ordering.infra.persistence.repository

import com.daon.commerce.order.ordering.infra.persistence.entity.OrderItemEntity
import org.springframework.data.jpa.repository.JpaRepository

interface OrderItemJpaRepository : JpaRepository<OrderItemEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderItemEntity>
}
