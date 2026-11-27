package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.daon.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.domain.ApplyOutcome
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class ApplyOrderEventService(
    private val rankingBucketRepository: RankingBucketRepository,
    private val rankingPolicy: RankingPolicy,
    private val clock: Clock,
) {
    operator fun invoke(command: ApplyOrderEventCommand): ApplyOutcome {
        val paidAt = command.paidAt
        val items = command.items
        if (paidAt == null || items.isNullOrEmpty()) {
            return ApplyOutcome.SKIPPED
        }
        val now = clock.instant()
        if (paidAt.isAfter(now.plus(rankingPolicy.futureTolerance))) {
            throw InvalidOrderSaleException(
                "paidAt is ahead of the clock by more than ${rankingPolicy.futureTolerance}",
            )
        }
        val effectivePaidAt = if (paidAt.isAfter(now)) now else paidAt
        return rankingBucketRepository.apply(
            eventId = command.eventId,
            bucket = rankingPolicy.window.bucketOf(effectivePaidAt),
            now = now,
            direction = command.direction,
            items = items,
        )
    }
}
