package com.commerce.order.payment.presentation.scheduler

import com.commerce.order.payment.application.RelayCouponCommandsService
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@Component
class RelayCouponCommandsScheduler(
    private val relayCouponCommandsService: RelayCouponCommandsService,
    @Value("\${commerce.relay-workers:1}") relayWorkers: Int,
) : DisposableBean {
    private val workerPool = Executors.newFixedThreadPool(relayWorkers)
    private val drainTasks = List(relayWorkers) { Callable { drain() } }

    @Scheduled(fixedDelay = 1000)
    fun run() {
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
