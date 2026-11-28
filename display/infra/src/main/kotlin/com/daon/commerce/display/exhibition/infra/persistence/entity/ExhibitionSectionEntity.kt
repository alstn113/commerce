package com.daon.commerce.display.exhibition.infra.persistence.entity

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.SectionType
import com.daon.commerce.display.exhibition.domain.SelectionType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "display_sections")
class ExhibitionSectionEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "page_id", nullable = false)
    var pageId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var type: SectionType,
    @Enumerated(EnumType.STRING)
    @Column(name = "selection_type", nullable = false, length = 10)
    var selectionType: SelectionType,
    @Column(nullable = false, length = 100)
    var title: String,
    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var status: DisplayStatus,
    @Column(name = "start_at", nullable = false)
    var startAt: Instant,
    @Column(name = "end_at", nullable = false)
    var endAt: Instant,
)
