package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.viewing.application.dto.ExhibitionItemResult
import com.daon.commerce.display.viewing.application.dto.ExhibitionSectionResult
import com.daon.commerce.display.viewing.application.dto.GetExhibitionQuery
import com.daon.commerce.display.viewing.application.dto.GetExhibitionResult
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.application.port.ExhibitionHeadPort
import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.domain.ExhibitionHead
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.HeadReading
import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

@Service
class GetExhibitionService(
    private val exhibitionHeadPort: ExhibitionHeadPort,
    private val exhibitionSnapshotPort: ExhibitionSnapshotPort,
    private val assembleExhibitionHandler: AssembleExhibitionHandler,
    private val viewingPolicy: ViewingPolicy,
    private val viewingStatistics: ViewingStatistics,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val jitterSeed = Random.nextLong()

    operator fun invoke(query: GetExhibitionQuery): GetExhibitionResult {
        val now = clock.instant()
        try {
            val result = serve(query.exhibitionId, now)
            viewingStatistics.count(ViewingMetric.EXHIBITION_RESPONSES, outcomeOf(result))
            viewingStatistics.recordServedAge(query.exhibitionId, Duration.between(result.asOf, now))
            return result
        } catch (exception: ExhibitionNotFoundException) {
            viewingStatistics.count(ViewingMetric.EXHIBITION_RESPONSES, OUTCOME_NOT_VISIBLE)
            viewingStatistics.clearServedAge(query.exhibitionId)
            throw exception
        } catch (exception: ExhibitionUnavailableException) {
            viewingStatistics.count(ViewingMetric.EXHIBITION_RESPONSES, OUTCOME_UNAVAILABLE)
            viewingStatistics.clearServedAge(query.exhibitionId)
            throw exception
        }
    }

    private fun serve(exhibitionId: Long, now: Instant): GetExhibitionResult {
        var reading = readHead(exhibitionId)
        var head = openHead(reading, exhibitionId, now)
        val local = exhibitionSnapshotPort.findLocal(exhibitionId)
        val snapshot: ExhibitionSnapshot
        if (isServable(local, head, now) && local != null) {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_VALUE, RESULT_HIT)
            snapshot = local
        } else {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_VALUE, RESULT_MISS)
            snapshot = assembleWaiting(exhibitionId, local, head)
            reading = readHead(exhibitionId)
            head = openHead(reading, exhibitionId, now)
            if (!isServable(snapshot, head, now)) {
                throw ExhibitionUnavailableException("assembled card is below the serve floor")
            }
        }
        if (snapshot.version > head.contentVersion) {
            reading = readHead(exhibitionId, fresh = true)
            head = openHead(reading, exhibitionId, now)
            if (snapshot.version > head.contentVersion || !isServable(snapshot, head, now)) {
                throw ExhibitionUnavailableException("head does not approve the card version")
            }
        }
        requestDueRefresh(snapshot, head, now)
        return resultOf(snapshot, head, reading, now)
    }

    private fun readHead(exhibitionId: Long, fresh: Boolean = false): HeadReading {
        val reading = if (fresh) exhibitionHeadPort.readFresh(exhibitionId) else exhibitionHeadPort.read(exhibitionId)
        if (reading.confirmedAge > viewingPolicy.headLease) {
            throw ExhibitionUnavailableException("head confirmation is older than the lease")
        }
        val tolerance = viewingPolicy.clockTolerance
        if (tolerance != null && reading.clockOffset.abs() > tolerance) {
            log.error("ALERT instance clock differs from the database by {}", reading.clockOffset)
            throw ExhibitionUnavailableException("instance clock is off")
        }
        return reading
    }

    private fun openHead(reading: HeadReading, exhibitionId: Long, now: Instant): ExhibitionHead {
        val head = reading.head
        if (head == null || !head.isOpenAt(now)) {
            throw ExhibitionNotFoundException(exhibitionId)
        }
        return head
    }

    private fun isServable(snapshot: ExhibitionSnapshot?, head: ExhibitionHead, now: Instant): Boolean {
        return snapshot != null &&
            snapshot.version >= head.minServeVersion &&
            snapshot.ageAt(now) <= viewingPolicy.maxCardAge
    }

    private fun assembleWaiting(
        exhibitionId: Long,
        previous: ExhibitionSnapshot?,
        head: ExhibitionHead,
    ): ExhibitionSnapshot {
        val trigger = if (previous == null) AssemblyTrigger.COLD else AssemblyTrigger.VERSION
        return when (
            val outcome = assembleExhibitionHandler.assembleAndWait(
                exhibitionId,
                trigger,
                head.minServeVersion,
            )
        ) {
            is AssemblyOutcome.Ready -> outcome.snapshot
            is AssemblyOutcome.NotFound -> throw ExhibitionNotFoundException(exhibitionId)
            is AssemblyOutcome.Failed -> throw ExhibitionUnavailableException("assembly failed: ${outcome.failure}")
        }
    }

    private fun requestDueRefresh(snapshot: ExhibitionSnapshot, head: ExhibitionHead, now: Instant) {
        if (snapshot.version < head.contentVersion) {
            assembleExhibitionHandler.refreshInBackground(
                snapshot.exhibitionId,
                AssemblyTrigger.VERSION,
                head.contentVersion,
            )
        } else if (!now.isBefore(snapshot.softUntil.plus(jitterOf(snapshot)))) {
            assembleExhibitionHandler.refreshInBackground(
                snapshot.exhibitionId,
                AssemblyTrigger.SOFT,
                head.contentVersion,
            )
        }
    }

    private fun jitterOf(snapshot: ExhibitionSnapshot): Duration {
        val bound = viewingPolicy.softJitter.toMillis().coerceAtLeast(1)
        val mixed = jitterSeed xor snapshot.observedAt.toEpochMilli() xor snapshot.exhibitionId
        return Duration.ofMillis(Math.floorMod(mixed, bound))
    }

    private fun resultOf(
        snapshot: ExhibitionSnapshot,
        head: ExhibitionHead,
        reading: HeadReading,
        now: Instant,
    ): GetExhibitionResult {
        val soldOutKnown = snapshot.ageAt(now) <= viewingPolicy.maxSoldOutAge
        return GetExhibitionResult(
            exhibitionId = snapshot.exhibitionId,
            title = snapshot.title,
            startAt = snapshot.startAt,
            endAt = snapshot.endAt,
            version = snapshot.version,
            asOf = snapshot.observedAt,
            stale = snapshot.version < head.contentVersion,
            sections = snapshot.sections
                .filter { section -> section.isVisibleAt(now) }
                .map { section ->
                    ExhibitionSectionResult(
                        title = section.title,
                        startAt = section.startAt,
                        endAt = section.endAt,
                        items = section.items.map { item ->
                            ExhibitionItemResult(
                                productId = item.productId,
                                name = item.name,
                                price = item.price,
                                soldOut = if (soldOutKnown) item.soldOut else null,
                            )
                        },
                    )
                },
            maxAge = maxAgeOf(snapshot, head, reading, now),
        )
    }

    private fun maxAgeOf(
        snapshot: ExhibitionSnapshot,
        head: ExhibitionHead,
        reading: HeadReading,
        now: Instant,
    ): Duration {
        val limits = listOfNotNull(
            viewingPolicy.maxResponseMaxAge,
            viewingPolicy.headLease.minus(reading.confirmedAge),
            Duration.between(now, head.endAt),
            viewingPolicy.maxCardAge.minus(snapshot.ageAt(now)),
            snapshot.nextBoundaryAfter(now)?.let { boundary -> Duration.between(now, boundary) },
        )
        return Duration.ofSeconds(limits.min().seconds.coerceAtLeast(0))
    }

    private fun outcomeOf(result: GetExhibitionResult): String {
        return when {
            result.sections.isEmpty() -> OUTCOME_EMPTY
            result.stale -> OUTCOME_STALE
            else -> OUTCOME_SERVED
        }
    }

    companion object {
        private const val LAYER_VALUE = "value"
        private const val RESULT_HIT = "hit"
        private const val RESULT_MISS = "miss"
        private const val OUTCOME_SERVED = "served"
        private const val OUTCOME_STALE = "stale"
        private const val OUTCOME_EMPTY = "empty"
        private const val OUTCOME_NOT_VISIBLE = "not_visible"
        private const val OUTCOME_UNAVAILABLE = "unavailable"
    }
}
