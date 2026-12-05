package com.commerce.order.outbox.presentation.scheduler

import org.slf4j.LoggerFactory
import org.springframework.core.task.TaskRejectedException
import org.springframework.scheduling.TaskScheduler
import java.util.concurrent.atomic.AtomicReference

internal class RelayTrigger(private val taskScheduler: TaskScheduler, private val drain: () -> Unit) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val state = AtomicReference(State.IDLE)

    fun poll() {
        if (state.compareAndSet(State.IDLE, State.ACTIVE)) {
            runDrain()
        }
    }

    fun wake() {
        val previous = state.getAndUpdate { current ->
            if (current == State.IDLE) State.ACTIVE else State.WAKE_REQUESTED
        }
        if (previous != State.IDLE) {
            return
        }
        try {
            taskScheduler.schedule(::runDrain, taskScheduler.clock.instant())
        } catch (exception: TaskRejectedException) {
            state.set(State.IDLE)
            log.debug("outbox relay wake-up rejected, polling will recover", exception)
        }
    }

    private fun runDrain() {
        do {
            state.set(State.ACTIVE)
            try {
                drain()
            } catch (failure: Throwable) {
                state.set(State.IDLE)
                throw failure
            }
        } while (!state.compareAndSet(State.ACTIVE, State.IDLE))
    }

    private enum class State {
        IDLE,
        ACTIVE,
        WAKE_REQUESTED,
    }
}
