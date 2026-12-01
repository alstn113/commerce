package com.commerce.display.exhibition.infra.persistence.entity

import com.commerce.display.exhibition.domain.DisplayStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "display_pages")
class ExhibitionPageEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var pageType: String = EXHIBITION_PAGE_TYPE,
    var title: String,
    @Enumerated(EnumType.STRING)
    var status: DisplayStatus,
    var startAt: Instant,
    var endAt: Instant,
    var contentVersion: Long = 1,
    var minServeVersion: Long = 1,
) {
    companion object {
        const val EXHIBITION_PAGE_TYPE = "EXHIBITION"
    }
}
