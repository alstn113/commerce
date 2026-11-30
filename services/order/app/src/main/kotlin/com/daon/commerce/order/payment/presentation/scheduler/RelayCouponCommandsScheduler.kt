package com.daon.commerce.order.payment.presentation.scheduler

import com.daon.commerce.order.config.CommerceProperties
import com.daon.commerce.order.config.WorkerOnly
import com.daon.commerce.order.payment.application.RelayCouponCommandsService
import org.springframework.beans.factory.DisposableBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.Executors

@Component
@WorkerOnly
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class RelayCouponCommandsScheduler(
    private val relayCouponCommandsService: RelayCouponCommandsService,
    commerceProperties: CommerceProperties,
) : DisposableBean {
    private val workers = commerceProperties.relayWorkers
    private val workerPool = Executors.newFixedThreadPool(workers)

    @Scheduled(fixedDelay = 1000)
    fun run() {
        (1..workers)
            .map { workerPool.submit { drain() } }
            .forEach { future -> future.get() }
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
