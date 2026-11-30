package com.daon.commerce.display.viewing.domain

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import java.time.Duration
import java.time.Instant

data class ExhibitionSnapshot(
    val exhibitionId: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val observedAt: Instant,
    val softUntil: Instant,
    val sections: List<SnapshotSection>,
) {
    val cardCount: Int
        get() {
            return sections.sumOf { section -> section.items.size }
        }

    fun ageAt(now: Instant): Duration {
        return Duration.between(observedAt, now)
    }

    fun isSoftExpiredAt(now: Instant): Boolean {
        return !now.isBefore(softUntil)
    }

    fun nextBoundaryAfter(now: Instant): Instant? {
        return sections
            .flatMap { section -> listOf(section.startAt, section.endAt) }
            .filter { boundary -> boundary.isAfter(now) }
            .minOrNull()
    }

    fun withVersion(newVersion: Long): ExhibitionSnapshot {
        return copy(version = newVersion)
    }

    fun isNewerThan(other: ExhibitionSnapshot): Boolean {
        return version > other.version || (version == other.version && observedAt.isAfter(other.observedAt))
    }

    companion object {
        fun assemble(
            exhibition: Exhibition,
            cards: List<ProductCard>,
            observedAt: Instant,
            softUntil: Instant,
        ): ExhibitionSnapshot {
            val servableCards = cards.filter { card -> card.onSale }.associateBy { card -> card.productId }
            val sections = exhibition.sections
                .filter { section -> section.status == DisplayStatus.PUBLISHED }
                .mapNotNull { section ->
                    val items = section.productIds.mapNotNull { productId -> servableCards[productId] }.map { card ->
                        SnapshotItem(
                            productId = card.productId,
                            name = card.name,
                            price = card.price,
                            soldOut = !card.purchasable,
                        )
                    }
                    if (items.isEmpty()) {
                        null
                    } else {
                        SnapshotSection(
                            title = section.title,
                            startAt = section.startAt,
                            endAt = section.endAt,
                            items = items,
                        )
                    }
                }
            return ExhibitionSnapshot(
                exhibitionId = exhibition.id,
                title = exhibition.title,
                startAt = exhibition.startAt,
                endAt = exhibition.endAt,
                version = exhibition.version,
                observedAt = observedAt,
                softUntil = softUntil,
                sections = sections,
            )
        }
    }
}
