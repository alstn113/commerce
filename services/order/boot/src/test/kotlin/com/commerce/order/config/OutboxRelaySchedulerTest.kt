package com.commerce.order.config

import com.commerce.order.outbox.application.CouponCommandStored
import com.commerce.order.outbox.application.OrderEventStored
import com.commerce.order.outbox.application.RelayOrderEventsService
import com.commerce.order.outbox.presentation.scheduler.RelayOrderEventsScheduler
import com.commerce.order.payment.application.RelayCouponCommandsService
import com.commerce.order.payment.presentation.scheduler.RelayCouponCommandsScheduler
import com.commerce.order.product.application.ProductEventStored
import com.commerce.order.product.application.RelayProductEventsService
import com.commerce.order.product.presentation.scheduler.RelayProductEventsScheduler
import io.kotest.matchers.collections.shouldHaveSize
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.core.env.MapPropertySource
import org.springframework.core.task.TaskRejectedException
import org.springframework.scheduling.TaskScheduler
import org.springframework.transaction.event.TransactionalEventListenerFactory
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionSynchronizationUtils
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ScheduledFuture

class OutboxRelaySchedulerTest {
    @Test
    fun `즉시 실행 예약이 거절되어도 다음 폴링이 릴레이를 실행한다`() {
        val relayOrderEventsService = mockk<RelayOrderEventsService>()
        every { relayOrderEventsService() } returns 0
        val taskScheduler = mockk<TaskScheduler>()
        every { taskScheduler.clock } returns Clock.systemUTC()
        every { taskScheduler.schedule(any<Runnable>(), any<Instant>()) } throws TaskRejectedException("test")
        val scheduler = RelayOrderEventsScheduler(relayOrderEventsService, taskScheduler)

        scheduler.wakeAfterCommit()
        verify(exactly = 0) { relayOrderEventsService() }
        scheduler.run()
        verify(exactly = 1) { relayOrderEventsService() }
    }

    @Test
    fun `커밋된 이벤트만 릴레이를 깨우고 폴링과 같은 발행 경로를 쓴다`() {
        val relayOrderEventsService = mockk<RelayOrderEventsService>()
        every { relayOrderEventsService() } returns 0
        val taskScheduler = mockk<TaskScheduler>()
        every { taskScheduler.clock } returns Clock.systemUTC()
        val scheduledTask = slot<Runnable>()
        every { taskScheduler.schedule(capture(scheduledTask), any<Instant>()) } returns mockk<ScheduledFuture<*>>()

        AnnotationConfigApplicationContext().use { context ->
            context.beanFactory.registerSingleton("taskScheduler", taskScheduler)
            context.beanFactory.registerSingleton("relayOrderEventsService", relayOrderEventsService)
            context.register(RelayOrderEventsScheduler::class.java, TransactionalEventListenerFactory::class.java)
            context.refresh()
            val scheduler = context.getBean(RelayOrderEventsScheduler::class.java)

            completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK) {
                context.publishEvent(OrderEventStored())
            }
            verify(exactly = 0) { taskScheduler.schedule(any<Runnable>(), any<Instant>()) }

            completeTransaction(TransactionSynchronization.STATUS_COMMITTED) {
                context.publishEvent(OrderEventStored())
                context.publishEvent(OrderEventStored())
                verify(exactly = 0) { taskScheduler.schedule(any<Runnable>(), any<Instant>()) }
            }
            verify(exactly = 1) { taskScheduler.schedule(any<Runnable>(), any<Instant>()) }
            scheduler.run()
            verify(exactly = 0) { relayOrderEventsService() }

            scheduledTask.captured.run()
            scheduler.run()
            verify(exactly = 2) { relayOrderEventsService() }
        }
    }

    @Test
    fun `마지막 묶음을 발행하는 동안 커밋 신호가 오면 한 번 더 조회한다`() {
        val eventRelay = mockk<RelayOrderEventsService>()
        val taskScheduler = mockk<TaskScheduler>()
        val scheduler = RelayOrderEventsScheduler(eventRelay, taskScheduler)
        every { eventRelay() } answers {
            repeat(3) { scheduler.wakeAfterCommit() }
            every { eventRelay() } returns 0
            1
        }

        scheduler.run()

        verify(exactly = 2) { eventRelay() }
        verify(exactly = 0) { taskScheduler.schedule(any<Runnable>(), any<Instant>()) }
    }

    @Test
    fun `상품과 쿠폰은 각자의 커밋 신호에만 반응하고 기존 릴레이를 실행한다`() {
        val productRelay = mockk<RelayProductEventsService>()
        val couponRelay = mockk<RelayCouponCommandsService>()
        every { productRelay() } returns 0
        every { couponRelay() } returns 0
        val taskScheduler = mockk<TaskScheduler>()
        val scheduledTasks = mutableListOf<Runnable>()
        every { taskScheduler.clock } returns Clock.systemUTC()
        every { taskScheduler.schedule(capture(scheduledTasks), any<Instant>()) } returns mockk<ScheduledFuture<*>>()

        AnnotationConfigApplicationContext().use { context ->
            context.environment.propertySources.addFirst(
                MapPropertySource("test", mapOf("commerce.relay-workers" to "2")),
            )
            context.beanFactory.registerSingleton("taskScheduler", taskScheduler)
            context.beanFactory.addEmbeddedValueResolver(context.environment::resolvePlaceholders)
            context.beanFactory.registerSingleton("productRelay", productRelay)
            context.beanFactory.registerSingleton("couponRelay", couponRelay)
            context.register(
                RelayProductEventsScheduler::class.java,
                RelayCouponCommandsScheduler::class.java,
                TransactionalEventListenerFactory::class.java,
            )
            context.refresh()
            val products = context.getBean(RelayProductEventsScheduler::class.java)
            val coupons = context.getBean(RelayCouponCommandsScheduler::class.java)

            context.publishEvent(ProductEventStored())
            context.publishEvent(CouponCommandStored())
            completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK) {
                context.publishEvent(ProductEventStored())
                context.publishEvent(CouponCommandStored())
            }
            scheduledTasks shouldHaveSize 0

            completeTransaction(TransactionSynchronization.STATUS_COMMITTED) {
                repeat(2) { context.publishEvent(ProductEventStored()) }
                scheduledTasks shouldHaveSize 0
            }
            scheduledTasks shouldHaveSize 1
            products.run()
            verify(exactly = 0) { productRelay() }
            scheduledTasks.single().run()
            verify(exactly = 1) { productRelay() }
            verify(exactly = 0) { couponRelay() }
            scheduledTasks.clear()

            completeTransaction(TransactionSynchronization.STATUS_COMMITTED) {
                repeat(2) { context.publishEvent(CouponCommandStored()) }
                scheduledTasks shouldHaveSize 0
            }
            scheduledTasks shouldHaveSize 1
            coupons.run()
            verify(exactly = 0) { couponRelay() }
            scheduledTasks.single().run()
            verify(exactly = 2) { couponRelay() }
            coupons.run()
            verify(exactly = 4) { couponRelay() }
            verify(exactly = 1) { productRelay() }
        }
    }

    private fun completeTransaction(status: Int, action: () -> Unit) {
        TransactionSynchronizationManager.setActualTransactionActive(true)
        TransactionSynchronizationManager.initSynchronization()
        try {
            action()
            TransactionSynchronizationUtils.triggerAfterCompletion(status)
        } finally {
            TransactionSynchronizationManager.clearSynchronization()
            TransactionSynchronizationManager.setActualTransactionActive(false)
        }
    }
}
