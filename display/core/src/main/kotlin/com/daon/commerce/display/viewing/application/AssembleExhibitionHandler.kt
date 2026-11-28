package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionCheckResult
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotPublishableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionProductsUnavailableException
import com.daon.commerce.display.exhibition.application.port.ExhibitionAssemblyPort
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.viewing.application.exception.ProductSourceUnavailableException
import com.daon.commerce.display.viewing.application.exception.SnapshotTooLargeException
import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.application.port.ProductCardPort
import com.daon.commerce.display.viewing.domain.AssemblyFailure
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.ProductCard
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Component
class AssembleExhibitionHandler(
    private val assemblyLaneHandler: AssemblyLaneHandler,
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionSnapshotPort: ExhibitionSnapshotPort,
    private val productCardPort: ProductCardPort,
    private val viewingPolicy: ViewingPolicy,
    private val clock: Clock,
) : ExhibitionAssemblyPort {
    private val log = LoggerFactory.getLogger(javaClass)

    fun refreshInBackground(exhibitionId: Long, trigger: AssemblyTrigger, minVersion: Long) {
        assemblyLaneHandler.submit(exhibitionId, trigger, minVersion) { requiredVersion, budget ->
            assembleStored(exhibitionId, requiredVersion, budget)
        }
    }

    fun assembleAndWait(exhibitionId: Long, trigger: AssemblyTrigger, minVersion: Long): AssemblyOutcome {
        val future = assemblyLaneHandler.submit(exhibitionId, trigger, minVersion) { requiredVersion, budget ->
            assembleStored(exhibitionId, requiredVersion, budget)
        }
        return await(future)
    }

    override fun check(exhibition: Exhibition): ExhibitionCheckResult {
        val future = assemblyLaneHandler.submitIndependent(exhibition.id, AssemblyTrigger.PUBLISH) { budget ->
            assemble(exhibition, save = false, budget = budget)
        }
        return when (val outcome = await(future)) {
            is AssemblyOutcome.Ready -> checkedOf(outcome.snapshot)

            is AssemblyOutcome.NotFound -> ExhibitionCheckResult(cardCount = 0, storeCommitted = { })

            is AssemblyOutcome.Failed ->
                throw ExhibitionProductsUnavailableException("assembly failed: ${outcome.failure}")
        }
    }

    override fun refresh(exhibitionId: Long, version: Long) {
        refreshInBackground(exhibitionId, AssemblyTrigger.PRIME, version)
    }

    private fun checkedOf(snapshot: ExhibitionSnapshot): ExhibitionCheckResult {
        try {
            exhibitionSnapshotPort.ensureStorable(snapshot)
        } catch (exception: SnapshotTooLargeException) {
            log.warn("exhibition snapshot is too large to publish: {}", exception.message)
            throw ExhibitionNotPublishableException("exhibition ${snapshot.exhibitionId} snapshot is too large")
        }
        return ExhibitionCheckResult(
            cardCount = snapshot.cardCount,
            storeCommitted = { newVersion -> store(snapshot.withVersion(newVersion)) },
        )
    }

    private fun await(future: CompletableFuture<AssemblyOutcome>): AssemblyOutcome {
        try {
            return future.get(viewingPolicy.assemblyDeadline.toNanos(), TimeUnit.NANOSECONDS)
        } catch (exception: TimeoutException) {
            return AssemblyOutcome.Failed(AssemblyFailure.WAIT_TIMEOUT)
        } catch (exception: ExecutionException) {
            return AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            return AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED)
        }
    }

    private fun assembleStored(exhibitionId: Long, minVersion: Long, budget: AssemblyBudget): AssemblyOutcome {
        if (budget.isExhausted()) {
            return AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)
        }
        val adopted = adoptShared(exhibitionId, minVersion)
        if (adopted != null) {
            return AssemblyOutcome.Ready(adopted)
        }
        if (budget.isExhausted()) {
            return AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)
        }
        val exhibition = try {
            exhibitionRepository.find(exhibitionId)
        } catch (exception: DataAccessException) {
            log.warn("assembly could not read exhibition {}: {}", exhibitionId, exception.javaClass.simpleName)
            return AssemblyOutcome.Failed(AssemblyFailure.STORE_UNAVAILABLE)
        }
        if (exhibition == null || exhibition.status != DisplayStatus.PUBLISHED) {
            return AssemblyOutcome.NotFound
        }
        return assemble(exhibition, save = true, budget = budget)
    }

    private fun adoptShared(exhibitionId: Long, minVersion: Long): ExhibitionSnapshot? {
        val shared = try {
            exhibitionSnapshotPort.findShared(exhibitionId)
        } catch (exception: DataAccessException) {
            log.warn("shared snapshot read failed: {}", exception.javaClass.simpleName)
            null
        }
        if (shared == null || shared.version < minVersion || shared.isSoftExpiredAt(clock.instant())) {
            return null
        }
        return shared
    }

    private fun assemble(exhibition: Exhibition, save: Boolean, budget: AssemblyBudget): AssemblyOutcome {
        val observedAt = clock.instant()
        val cards = try {
            lookupAll(exhibition.sections.flatMap { section -> section.productIds }.distinct(), budget)
        } catch (exception: ProductSourceUnavailableException) {
            log.warn("assembly could not read products: exhibition={}", exhibition.id)
            return AssemblyOutcome.Failed(AssemblyFailure.PRODUCTS_UNAVAILABLE)
        } ?: return AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)
        val snapshot = ExhibitionSnapshot.assemble(
            exhibition = exhibition,
            cards = cards,
            observedAt = observedAt,
            softUntil = observedAt.plus(viewingPolicy.softTtl),
        )
        if (!save) {
            return AssemblyOutcome.Ready(snapshot)
        }
        val stored = store(snapshot) ?: return AssemblyOutcome.Failed(AssemblyFailure.TOO_LARGE)
        return AssemblyOutcome.Ready(stored)
    }

    private fun lookupAll(productIds: List<Long>, budget: AssemblyBudget): List<ProductCard>? {
        val cards = mutableListOf<ProductCard>()
        for (chunk in productIds.chunked(viewingPolicy.chunkSize)) {
            if (budget.isExhausted()) {
                return null
            }
            cards += productCardPort.lookup(chunk)
        }
        return cards
    }

    private fun store(snapshot: ExhibitionSnapshot): ExhibitionSnapshot? {
        try {
            if (exhibitionSnapshotPort.save(snapshot) == SnapshotSaveOutcome.NEWER_EXISTS) {
                return exhibitionSnapshotPort.findShared(snapshot.exhibitionId) ?: snapshot
            }
        } catch (exception: SnapshotTooLargeException) {
            log.error("ALERT exhibition snapshot is too large: {}", exception.message)
            return null
        } catch (exception: DataAccessException) {
            log.warn("shared snapshot write failed: {}", exception.javaClass.simpleName)
        }
        return snapshot
    }
}
