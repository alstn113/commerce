package com.commerce.order.payment.presentation.scheduler

import com.commerce.order.outbox.application.CouponCommandStored
import com.commerce.order.outbox.presentation.scheduler.RelayTrigger
import com.commerce.order.payment.application.RelayCouponCommandsService
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@Component
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true", matchIfMissing = true)
class RelayCouponCommandsScheduler(
    private val relayCouponCommandsService: RelayCouponCommandsService,
    taskScheduler: TaskScheduler,
    @Value("\${commerce.relay-workers:1}") relayWorkers: Int,
) : DisposableBean {
    private val workerPool = Executors.newFixedThreadPool(relayWorkers)
    private val drainTasks = List(relayWorkers) { Callable { drain() } }

    private val relay = RelayTrigger(taskScheduler, ::drainWorkers)

    @Scheduled(fixedDelayString = "\${commerce.coupon-commands-poll-delay:PT2S}")
    fun run() {
        relay.poll()
    }

    @TransactionalEventListener(CouponCommandStored::class)
    fun wakeAfterCommit() {
        relay.wake()
    }

    private fun drainWorkers() {
        workerPool.invokeAll(drainTasks).forEach { future -> future.get() }
    }

    override fun destroy() {
        workerPool.shutdownNow()
    }

    private fun drain() {
        do {
            val relayed = relayCouponCommandsService()
        } while (relayed == RelayCouponCommandsService.BATCH_SIZE)
    }
}
