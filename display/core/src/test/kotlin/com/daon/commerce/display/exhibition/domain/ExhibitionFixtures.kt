package com.daon.commerce.display.exhibition.domain

import java.time.Instant

val PAGE_START: Instant = Instant.parse("2026-12-01T00:00:00Z")
val PAGE_END: Instant = Instant.parse("2026-12-15T00:00:00Z")

fun sectionOf(
    productIds: List<Long>,
    title: String = "신상품",
    status: DisplayStatus = DisplayStatus.PUBLISHED,
    startAt: Instant = PAGE_START,
    endAt: Instant = PAGE_END,
    sortOrder: Int = 1,
): ExhibitionSection {
    return ExhibitionSection(
        title = title,
        type = SectionType.PRODUCT_LIST,
        selectionType = SelectionType.MANUAL,
        sortOrder = sortOrder,
        status = status,
        startAt = startAt,
        endAt = endAt,
        productIds = productIds,
    )
}

fun exhibitionOf(
    sections: List<ExhibitionSection>,
    status: DisplayStatus = DisplayStatus.PUBLISHED,
    startAt: Instant = PAGE_START,
    endAt: Instant = PAGE_END,
    version: Long = 7,
    minServeVersion: Long = 1,
): Exhibition {
    return Exhibition(
        id = 1,
        title = "겨울 맞이 기획전",
        status = status,
        startAt = startAt,
        endAt = endAt,
        version = version,
        minServeVersion = minServeVersion,
        sections = sections,
    )
}
