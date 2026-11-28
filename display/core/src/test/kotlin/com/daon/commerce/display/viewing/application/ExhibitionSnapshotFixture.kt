package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import java.time.Duration
import java.time.Instant

object ExhibitionSnapshotFixture {
    fun snapshotOf(version: Long, observedAt: Instant): ExhibitionSnapshot {
        return ExhibitionSnapshot(
            exhibitionId = 1,
            title = "곧 시작",
            startAt = observedAt,
            endAt = observedAt.plusSeconds(3_600),
            version = version,
            observedAt = observedAt,
            softUntil = observedAt.plus(Duration.ofSeconds(30)),
            sections = emptyList(),
        )
    }
}
