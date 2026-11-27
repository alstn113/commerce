package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.common.domain.ProductStatus
import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.application.port.ProductStatusPort
import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.PopularProduct
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.domain.RankedProduct
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SnapshotSaveOutcome
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Component
class PopularSnapshotRefreshHandler(
    private val rankingLockPort: RankingLockPort,
    private val rankingBucketRepository: RankingBucketRepository,
    private val rankingRebuildRepository: RankingRebuildRepository,
    private val popularSnapshotRepository: PopularSnapshotRepository,
    private val productStatusPort: ProductStatusPort,
    private val rankingPolicy: RankingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)
    private val lastAttemptNanos = AtomicLong(System.nanoTime() - rankingPolicy.refreshAttemptGap.toNanos())
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "popular-refresh").apply { isDaemon = true }
    }

    fun requestRefresh() {
        val nowNanos = System.nanoTime()
        if (nowNanos - lastAttemptNanos.get() < rankingPolicy.refreshAttemptGap.toNanos()) {
            return
        }
        if (!running.compareAndSet(false, true)) {
            return
        }
        lastAttemptNanos.set(nowNanos)
        try {
            executor.execute {
                try {
                    refresh(requireStale = true)
                } finally {
                    running.set(false)
                }
            }
        } catch (exception: RejectedExecutionException) {
            running.set(false)
        }
    }

    fun refresh(requireStale: Boolean): RefreshPopularSnapshotResult {
        try {
            val token = rankingLockPort.acquire(RankingLockName.REFRESH, rankingPolicy.refreshLockTtl)
                ?: return RefreshPopularSnapshotResult.LOCK_NOT_ACQUIRED
            try {
                return build(requireStale = requireStale, token = token)
            } finally {
                release(token)
            }
        } catch (exception: OrderUnavailableException) {
            log.warn("popular refresh kept the old snapshot: {}", exception.message)
            return RefreshPopularSnapshotResult.ORDER_UNAVAILABLE
        } catch (exception: DataAccessException) {
            log.warn("popular refresh failed: {}", exception.javaClass.simpleName)
            return RefreshPopularSnapshotResult.STORAGE_UNAVAILABLE
        }
    }

    private fun build(
        requireStale: Boolean,
        token: String,
    ): RefreshPopularSnapshotResult {
        val now = clock.instant()
        if (requireStale && popularSnapshotRepository.find()?.isFreshAt(now) == true) {
            return RefreshPopularSnapshotResult.STILL_FRESH
        }
        if (rankingRebuildRepository.readyAt() == null) {
            return RefreshPopularSnapshotResult.NOT_READY
        }
        val candidates = rankingBucketRepository
            .topCandidates(rankingPolicy.window.bucketsAt(now), rankingPolicy.candidates)
            .sortedWith(compareByDescending<RankedProduct> { candidate -> candidate.score }.thenBy { it.productId })
        val statuses = productStatusPort
            .lookup(candidates.map { candidate -> candidate.productId })
            .filter { status -> status.status == ProductStatus.ON_SALE }
            .associateBy { status -> status.productId }
        val items = candidates
            .mapNotNull { candidate -> statuses[candidate.productId] }
            .take(rankingPolicy.snapshotSize)
            .map { status -> PopularProduct(productId = status.productId, name = status.name, price = status.price) }
        val snapshot = PopularSnapshot(
            builtAt = now,
            softUntil = now.plus(rankingPolicy.softTtl),
            items = items,
        )
        return when (popularSnapshotRepository.save(snapshot, token)) {
            SnapshotSaveOutcome.SAVED -> RefreshPopularSnapshotResult.REFRESHED
            SnapshotSaveOutcome.LOCK_LOST -> RefreshPopularSnapshotResult.LOCK_LOST
            SnapshotSaveOutcome.NEWER_EXISTS -> RefreshPopularSnapshotResult.NEWER_EXISTS
        }
    }

    private fun release(token: String) {
        try {
            rankingLockPort.release(RankingLockName.REFRESH, token)
        } catch (exception: DataAccessException) {
            log.warn("popular refresh lock release failed: {}", exception.javaClass.simpleName)
        }
    }
}
