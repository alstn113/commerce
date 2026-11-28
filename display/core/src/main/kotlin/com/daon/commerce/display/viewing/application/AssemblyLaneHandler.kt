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
import java.util.concurrent.atomic.AtomicLong

@Component
class AssemblyLaneHandler(
    private val monotonicClockPort: MonotonicClockPort,
    private val viewingPolicy: ViewingPolicy,
    private val viewingStatistics: ViewingStatistics,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(javaClass)
    private val flights = ConcurrentHashMap<Long, Flight>()
    private val failedAtNanos = ConcurrentHashMap<Long, Long>()

    @Volatile private var pausedUntilNanos = monotonicClockPort.nanoTime()

    @Volatile private var prunedAtNanos = monotonicClockPort.nanoTime()
    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(viewingPolicy.queueCapacity),
    ) { task ->
        Thread(task, "display-assembly").apply { isDaemon = true }
    }

    fun queuedCount(): Int {
        return executor.queue.size
    }

    override fun close() {
        executor.shutdownNow()
    }

    fun submit(
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        minVersion: Long,
        task: (Long, AssemblyBudget) -> AssemblyOutcome,
    ): CompletableFuture<AssemblyOutcome> {
        var started: Flight? = null
        val flight = checkNotNull(
            flights.compute(exhibitionId) { _, current ->
                if (current == null) {
                    Flight(minVersion).also { created -> started = created }
                } else {
                    current.raise(minVersion)
                    current
                }
            },
        )
        val created = started
        if (created != null) {
            runFlight(created, exhibitionId, trigger, task, previous = null)
        }
        return flight.future
    }

    fun submitIndependent(
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ): CompletableFuture<AssemblyOutcome> {
        return enqueue(exhibitionId, trigger, task)
    }

    private fun runFlight(
        flight: Flight,
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        task: (Long, AssemblyBudget) -> AssemblyOutcome,
        previous: AssemblyOutcome?,
    ) {
        enqueue(exhibitionId, trigger) { budget -> task(flight.startRun(), budget) }
            .whenComplete { outcome, failure ->
                val result = if (failure == null) outcome else AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED)
                try {
                    concludeFlight(flight, exhibitionId, task, previous, result)
                } catch (exception: Exception) {
                    log.error("ALERT assembly flight could not conclude: exhibition={}", exhibitionId, exception)
                    flights.remove(exhibitionId, flight)
                    flight.future.complete(AssemblyOutcome.Failed(AssemblyFailure.UNEXPECTED))
                }
            }
    }

    private fun concludeFlight(
        flight: Flight,
        exhibitionId: Long,
        task: (Long, AssemblyBudget) -> AssemblyOutcome,
        previous: AssemblyOutcome?,
        result: AssemblyOutcome,
    ) {
        val outcome = if (previous != null && result is AssemblyOutcome.Failed) previous else result
        val remaining = flights.compute(exhibitionId) { _, current ->
            when {
                current !== flight -> current
                previous == null && flight.isBehind(outcome) -> current
                else -> null
            }
        }
        if (remaining === flight) {
            runFlight(flight, exhibitionId, AssemblyTrigger.VERSION, task, previous = outcome)
        } else {
            flight.future.complete(outcome)
        }
    }

    private fun enqueue(
        exhibitionId: Long,
        trigger: AssemblyTrigger,
        task: (AssemblyBudget) -> AssemblyOutcome,
    ): CompletableFuture<AssemblyOutcome> {
        val future = CompletableFuture<AssemblyOutcome>()
        val enqueuedAt = monotonicClockPort.nanoTime()
        pruneFailures(enqueuedAt)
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

    private fun pruneFailures(now: Long) {
        val gap = viewingPolicy.attemptGap.toNanos()
        if (now - prunedAtNanos < gap) {
            return
        }
        prunedAtNanos = now
        failedAtNanos.values.removeIf { failedAt -> now - failedAt >= gap }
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

    private class Flight(requiredVersion: Long) {
        val future = CompletableFuture<AssemblyOutcome>()
        private val required = AtomicLong(requiredVersion)

        @Volatile private var usedVersion = requiredVersion

        fun raise(version: Long) {
            required.accumulateAndGet(version) { current, candidate -> maxOf(current, candidate) }
        }

        fun startRun(): Long {
            usedVersion = required.get()
            return usedVersion
        }

        fun isBehind(outcome: AssemblyOutcome): Boolean {
            val needed = required.get()
            return outcome is AssemblyOutcome.Ready && needed > usedVersion && outcome.snapshot.version < needed
        }
    }
}
