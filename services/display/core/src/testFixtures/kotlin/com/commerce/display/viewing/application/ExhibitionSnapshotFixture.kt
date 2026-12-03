package com.commerce.display.viewing.application

import com.commerce.display.viewing.domain.ExhibitionSnapshot
import com.commerce.display.viewing.domain.SnapshotSection
import java.time.Duration
import java.time.Instant

object ExhibitionSnapshotFixture {
    fun snapshotOf(
        version: Long,
        observedAt: Instant,
        title: String = "곧 시작",
        startAt: Instant = observedAt,
        endAt: Instant = startAt.plusSeconds(3_600),
        sections: List<SnapshotSection> = emptyList(),
    ): ExhibitionSnapshot {
        return ExhibitionSnapshot(
            exhibitionId = 1,
            title = title,
            startAt = startAt,
            endAt = endAt,
            version = version,
            observedAt = observedAt,
            softUntil = observedAt.plus(Duration.ofSeconds(30)),
            sections = sections,
        )
    }
}
