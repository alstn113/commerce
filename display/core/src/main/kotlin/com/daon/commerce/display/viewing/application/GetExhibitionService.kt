package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.viewing.application.dto.ExhibitionItemResult
import com.daon.commerce.display.viewing.application.dto.ExhibitionSectionResult
import com.daon.commerce.display.viewing.application.dto.GetExhibitionQuery
import com.daon.commerce.display.viewing.application.dto.GetExhibitionResult
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.domain.ExhibitionHead
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.HeadReading
import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

@Service
class GetExhibitionService(
    private val headConfirmationHandler: HeadConfirmationHandler,
    private val exhibitionSnapshotPort: ExhibitionSnapshotPort,
    private val assembleExhibitionHandler: AssembleExhibitionHandler,
    private val viewingPolicy: ViewingPolicy,
    private val viewingStatistics: ViewingStatistics,
    private val clock: Clock,
) {
    private val jitterSeed = Random.nextLong()

    operator fun invoke(query: GetExhibitionQuery): GetExhibitionResult {
        try {
            val result = serve(query.exhibitionId)
            viewingStatistics.count(ViewingMetric.EXHIBITION_RESPONSES, outcomeOf(result))
            viewingStatistics.recordServedAge(query.exhibitionId, Duration.between(result.asOf, clock.instant()))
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

    private fun serve(exhibitionId: Long): GetExhibitionResult {
        var confirmation = confirm(exhibitionId)
        val local = exhibitionSnapshotPort.findLocal(exhibitionId)
        val snapshot: ExhibitionSnapshot
        if (local != null && isServable(local, confirmation)) {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_VALUE, RESULT_HIT)
            snapshot = local
        } else {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_VALUE, RESULT_MISS)
            snapshot = assembleWaiting(exhibitionId, local, confirmation.head)
            confirmation = confirm(exhibitionId)
        }
        if (snapshot.version > confirmation.head.contentVersion) {
            confirmation = confirm(exhibitionId, fresh = true)
            if (snapshot.version > confirmation.head.contentVersion) {
                throw ExhibitionUnavailableException("head does not approve the card version")
            }
        }
        if (!isServable(snapshot, confirmation)) {
            throw ExhibitionUnavailableException("card is below the serve floor or too old")
        }
        headConfirmationHandler.requireWithinLease(confirmation.reading)
        requestDueRefresh(snapshot, confirmation)
        return resultOf(snapshot, confirmation)
    }

    private fun confirm(exhibitionId: Long, fresh: Boolean = false): HeadConfirmation {
        val reading = if (fresh) {
            headConfirmationHandler.readFresh(exhibitionId)
        } else {
            headConfirmationHandler.read(exhibitionId)
        }
        val now = clock.instant()
        val head = reading.head
        if (head == null || !head.isOpenAt(now)) {
            throw ExhibitionNotFoundException(exhibitionId)
        }
        return HeadConfirmation(reading, head, now)
    }

    private fun isServable(snapshot: ExhibitionSnapshot, confirmation: HeadConfirmation): Boolean {
        return snapshot.version >= confirmation.head.minServeVersion &&
            snapshot.ageAt(confirmation.now) <= viewingPolicy.maxCardAge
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

    private fun requestDueRefresh(snapshot: ExhibitionSnapshot, confirmation: HeadConfirmation) {
        if (snapshot.version < confirmation.head.contentVersion) {
            assembleExhibitionHandler.refreshInBackground(
                snapshot.exhibitionId,
                AssemblyTrigger.VERSION,
                confirmation.head.contentVersion,
            )
        } else if (!confirmation.now.isBefore(snapshot.softUntil.plus(jitterOf(snapshot)))) {
            assembleExhibitionHandler.refreshInBackground(
                snapshot.exhibitionId,
                AssemblyTrigger.SOFT,
                confirmation.head.contentVersion,
            )
        }
    }

    private fun jitterOf(snapshot: ExhibitionSnapshot): Duration {
        val bound = viewingPolicy.softJitter.toMillis().coerceAtLeast(1)
        val mixed = jitterSeed xor snapshot.observedAt.toEpochMilli() xor snapshot.exhibitionId
        return Duration.ofMillis(Math.floorMod(mixed, bound))
    }

    private fun resultOf(snapshot: ExhibitionSnapshot, confirmation: HeadConfirmation): GetExhibitionResult {
        val now = confirmation.now
        val soldOutKnown = snapshot.ageAt(now) <= viewingPolicy.maxSoldOutAge
        return GetExhibitionResult(
            exhibitionId = snapshot.exhibitionId,
            title = snapshot.title,
            startAt = snapshot.startAt,
            endAt = snapshot.endAt,
            version = snapshot.version,
            asOf = snapshot.observedAt,
            stale = snapshot.version < confirmation.head.contentVersion,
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
            maxAge = maxAgeOf(snapshot, confirmation, soldOutKnown),
        )
    }

    private fun maxAgeOf(
        snapshot: ExhibitionSnapshot,
        confirmation: HeadConfirmation,
        soldOutKnown: Boolean,
    ): Duration {
        val now = confirmation.now
        val cardAge = snapshot.ageAt(now)
        val limits = listOfNotNull(
            viewingPolicy.maxResponseMaxAge,
            viewingPolicy.headLease.minus(headConfirmationHandler.ageOf(confirmation.reading)),
            Duration.between(now, confirmation.head.endAt),
            viewingPolicy.maxCardAge.minus(cardAge),
            if (soldOutKnown) viewingPolicy.maxSoldOutAge.minus(cardAge) else null,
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

    private class HeadConfirmation(val reading: HeadReading, val head: ExhibitionHead, val now: Instant)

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
