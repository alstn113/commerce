package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.infra.persistence.entity.ProductEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.NativeQuery

interface ProductJpaRepository : JpaRepository<ProductEntity, Long> {
    @NativeQuery("SELECT id FROM products WHERE id = :id FOR UPDATE")
    fun lockById(id: Long): Long?
}
