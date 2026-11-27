package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.port.ProductSalesPort
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.PublishOutcome
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.util.UUID

@Service
class RebuildRankingService(
    private val rankingLockPort: RankingLockPort,
    private val rankingRebuildRepository: RankingRebuildRepository,
    private val productSalesPort: ProductSalesPort,
    private val rankingPolicy: RankingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(command: RebuildRankingCommand): RebuildRankingResult {
        try {
            if (command.requireDue && !isDue()) {
                return RebuildRankingResult.NOT_DUE
            }
            val token = rankingLockPort.acquire(RankingLockName.REBUILD, rankingPolicy.rebuildLease)
                ?: return RebuildRankingResult.LOCK_NOT_ACQUIRED
            try {
                return rebuildWithRetries(token)
            } finally {
                release(token)
            }
        } catch (exception: DataAccessException) {
            log.warn("ranking rebuild failed: {}", exception.javaClass.simpleName)
            return RebuildRankingResult.FAILED
        }
    }

    private fun isDue(): Boolean {
        val readyAt = rankingRebuildRepository.readyAt() ?: return true
        return !clock.instant().isBefore(readyAt.plus(rankingPolicy.rebuildInterval))
    }

    private fun rebuildWithRetries(token: String): RebuildRankingResult {
        repeat(rankingPolicy.rebuildAttempts) {
            val attempt = rebuildOnce(token)
            if (attempt != Attempt.RETRY) {
                return if (attempt == Attempt.REBUILT) RebuildRankingResult.REBUILT else RebuildRankingResult.FAILED
            }
        }
        return RebuildRankingResult.FAILED
    }

    private fun rebuildOnce(token: String): Attempt {
        val runId = UUID.randomUUID().toString()
        val buckets = rankingPolicy.window.bucketsAt(clock.instant())
        try {
            if (!rankingRebuildRepository.begin(runId = runId, lockToken = token)) {
                return Attempt.FAILED
            }
            val startedAt = clock.instant()
            for (bucket in buckets.asReversed()) {
                if (!fill(runId = runId, bucket = bucket, startedAt = startedAt)) {
                    discard(runId = runId, buckets = buckets)
                    return Attempt.FAILED
                }
            }
            val outcome = rankingRebuildRepository.publish(
                runId = runId,
                lockToken = token,
                buckets = buckets,
                now = clock.instant(),
            )
            if (outcome == PublishOutcome.REJECTED) {
                discard(runId = runId, buckets = buckets)
                return Attempt.FAILED
            }
            return Attempt.REBUILT
        } catch (exception: OrderUnavailableException) {
            log.warn("ranking rebuild stopped, order is unavailable: {}", exception.message)
            discard(runId = runId, buckets = buckets)
            return Attempt.FAILED
        } catch (exception: DataAccessException) {
            log.warn("ranking rebuild run {} is dropped: {}", runId, exception.javaClass.simpleName)
            discard(runId = runId, buckets = buckets)
            return Attempt.RETRY
        }
    }

    private fun fill(
        runId: String,
        bucket: Long,
        startedAt: Instant,
    ): Boolean {
        val from = rankingPolicy.window.startOf(bucket)
        val to = minOf(rankingPolicy.window.endOf(bucket), startedAt)
        if (!from.isBefore(to)) {
            return true
        }
        var cursor: String? = null
        do {
            val page = productSalesPort.fetchPage(
                from = from,
                to = to,
                cursor = cursor,
                pageOrders = rankingPolicy.rebuildPageOrders,
            )
            if (page.items.isNotEmpty() && !rankingRebuildRepository.addPage(runId, bucket, page.items)) {
                return false
            }
            if (page.nextCursor != null && page.nextCursor == cursor) {
                throw OrderUnavailableException("order returned the same cursor twice")
            }
            cursor = page.nextCursor
        } while (cursor != null)
        return true
    }

    private fun discard(
        runId: String,
        buckets: List<Long>,
    ) {
        try {
            rankingRebuildRepository.discard(runId, buckets)
        } catch (exception: DataAccessException) {
            log.warn("ranking rebuild run {} left temporary keys to expire: {}", runId, exception.javaClass.simpleName)
        }
    }

    private fun release(token: String) {
        try {
            rankingLockPort.release(RankingLockName.REBUILD, token)
        } catch (exception: DataAccessException) {
            log.warn("ranking rebuild lock release failed: {}", exception.javaClass.simpleName)
        }
    }

    private enum class Attempt {
        REBUILT,
        FAILED,
        RETRY,
    }
}
