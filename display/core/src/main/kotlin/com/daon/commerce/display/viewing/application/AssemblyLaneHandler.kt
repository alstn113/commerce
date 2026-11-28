package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.viewing.domain.AssemblyFailure
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@Component
class AssemblyLaneHandler(
    private val monotonicClockPort: MonotonicClockPort,
    private val viewingPolicy: ViewingPolicy,
    private val viewingStatistics: ViewingStatistics,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val flights = ConcurrentHashMap<Long, CompletableFuture<AssemblyOutcome>>()
    private val failedAtNanos = ConcurrentHashMap<Long, Long>()

    @Volatile private var pausedUntilNanos = monotonicClockPort.nanoTime()
    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(viewingPolicy.queueCapacity),
    ) { task ->
        Thread(task, "display-assembly").apply { isDaemon = true }
    }

    fun clearFailures() {
        failedAtNanos.clear()
        pausedUntilNanos = monotonicClockPort.nanoTime()
    }

    fun queuedCount(): Int {
        return executor.queue.size
    }

    fun submit(
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        singleFlight: Boolean,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ): CompletableFuture<AssemblyOutcome> {
        if (!singleFlight) {
            return enqueue(exhibitionId, trigger, task)
        }
        val created = CompletableFuture<AssemblyOutcome>()
        val existing = flights.putIfAbsent(exhibitionId, created)
        if (existing != null) {
            return existing
        }
        created.whenComplete { _, _ -> flights.remove(exhibitionId, created) }
        enqueue(exhibitionId, trigger, task).whenComplete { outcome, failure ->
            if (failure == null) {
                created.complete(outcome)
            } else {
                created.complete(AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED))
            }
        }
        return created
    }

    private fun enqueue(
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ): CompletableFuture<AssemblyOutcome> {
        val future = CompletableFuture<AssemblyOutcome>()
        val enqueuedAt = monotonicClockPort.nanoTime()
        if (isInFailureGap(exhibitionId, enqueuedAt)) {
            return rejected(future, trigger, AssemblyFailure.RECENTLY_FAILED)
        }
        val budget = AssemblyBudget(enqueuedAt + viewingPolicy.assemblyDeadline.toNanos(), monotonicClockPort)
        try {
            executor.execute { run(future, exhibitionId, trigger, budget, task) }
        } catch (exception: RejectedExecutionException) {
            log.warn("assembly queue is full: exhibition={}", exhibitionId)
            return rejected(future, trigger, AssemblyFailure.QUEUE_FULL)
        }
        return future
    }

    private fun run(
        future: CompletableFuture<AssemblyOutcome>,
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        budget: AssemblyBudget,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ) {
        if (budget.isExhausted()) {
            rejected(future, trigger, AssemblyFailure.EXPIRED)
            return
        }
        if (monotonicClockPort.nanoTime() - pausedUntilNanos < 0) {
            rejected(future, trigger, AssemblyFailure.PAUSED)
            return
        }
        val outcome = execute(exhibitionId, budget, task)
        record(trigger, outcome)
        if (outcome is AssemblyOutcome.Failed) {
            val failedAt = monotonicClockPort.nanoTime()
            failedAtNanos[exhibitionId] = failedAt
            pausedUntilNanos = failedAt + viewingPolicy.failurePause.toNanos()
        }
        future.complete(outcome)
    }

    private fun execute(
        exhibitionId: Long,
        budget: AssemblyBudget,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ): AssemblyOutcome {
        try {
            return task(budget)
        } catch (exception: Exception) {
            log.error("ALERT assembly failed unexpectedly: exhibition={}", exhibitionId, exception)
            return AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED)
        }
    }

    private fun isInFailureGap(exhibitionId: Long, now: Long): Boolean {
        val failedAt = failedAtNanos[exhibitionId] ?: return false
        if (now - failedAt < viewingPolicy.attemptGap.toNanos()) {
            return true
        }
        failedAtNanos.remove(exhibitionId, failedAt)
        return false
    }

    private fun rejected(
        future: CompletableFuture<AssemblyOutcome>,
        trigger: AssemblyTrigger,
        failure: AssemblyFailure,
    ): CompletableFuture<AssemblyOutcome> {
        val outcome = AssemblyOutcome.Failed(failure)
        record(trigger, outcome)
        future.complete(outcome)
        return future
    }

    private fun record(trigger: AssemblyTrigger, outcome: AssemblyOutcome) {
        val result = when (outcome) {
            is AssemblyOutcome.Ready -> "ok"
            is AssemblyOutcome.NotFound -> "ok"
            is AssemblyOutcome.Failed -> if (outcome.failure == AssemblyFailure.EXPIRED) "expired" else "fail"
        }
        viewingStatistics.count(ViewingMetric.ASSEMBLIES, trigger.name.lowercase(), result)
    }
}
