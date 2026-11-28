package com.daon.commerce.display.exhibition.infra.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "display_items")
class ExhibitionItemEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "section_id", nullable = false)
    var sectionId: Long,
    @Column(name = "product_id", nullable = false)
    var productId: Long,
    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int,
)
