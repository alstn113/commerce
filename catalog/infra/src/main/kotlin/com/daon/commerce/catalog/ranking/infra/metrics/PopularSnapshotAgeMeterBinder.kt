package com.daon.commerce.catalog.ranking.infra.metrics

import com.daon.commerce.catalog.common.infra.metrics.BacklogAgeMeterBinder
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class PopularSnapshotAgeMeterBinder(private val popularSnapshotRepository: PopularSnapshotRepository, clock: Clock) :
    BacklogAgeMeterBinder(
        clock = clock,
        pipeline = "popular-snapshot",
        threadName = "catalog-popular-snapshot",
    ) {
    override fun readLastObservedAt(): Instant? {
        return popularSnapshotRepository.find()?.builtAt
    }
}
