package com.daon.commerce.display.exhibition.infra.persistence.entity

import com.daon.commerce.display.exhibition.domain.DisplayStatus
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
@Table(name = "display_pages")
class ExhibitionPageEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "page_type", nullable = false, length = 20)
    var pageType: String = EXHIBITION_PAGE_TYPE,
    @Column(nullable = false, length = 100)
    var title: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    var status: DisplayStatus,
    @Column(name = "start_at", nullable = false)
    var startAt: Instant,
    @Column(name = "end_at", nullable = false)
    var endAt: Instant,
    @Column(name = "content_version", nullable = false)
    var contentVersion: Long = 1,
    @Column(name = "min_serve_version", nullable = false)
    var minServeVersion: Long = 1,
) {
    companion object {
        const val EXHIBITION_PAGE_TYPE = "EXHIBITION"
    }
}
