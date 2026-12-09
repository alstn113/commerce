package com.commerce.display.exhibition.infra.persistence.entity

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.SectionType
import com.commerce.display.exhibition.domain.SelectionType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "exhibition_sections")
class ExhibitionSectionEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var exhibitionId: Long,
    @Enumerated(EnumType.STRING)
    var type: SectionType,
    @Enumerated(EnumType.STRING)
    var selectionType: SelectionType,
    var title: String,
    var sortOrder: Int,
    @Enumerated(EnumType.STRING)
    var status: DisplayStatus,
    var startAt: Instant,
    var endAt: Instant,
)
