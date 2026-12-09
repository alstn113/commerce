package com.commerce.order.config

import com.commerce.order.OrderApplication
import com.commerce.support.backgroundTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.scheduling.annotation.Scheduled
import java.time.Duration

class SchedulerLockAnnotationTest {
    @Test
    fun `릴레이가 아닌 모든 스케줄러는 SchedulerLock이 있고 이름이 겹치지 않으며 최대 보유는 연장 최소 30초 이상이고 최소 보유보다 길다`() {
        runDefinitionsOnly(OrderApplication::class.java).use { context ->
            val scheduled = context
                .backgroundTypes()
                .flatMap { type -> type.declaredMethods.toList() }
                .filter { method -> method.isAnnotationPresent(Scheduled::class.java) }
                .filterNot { method -> method.declaringClass.simpleName.startsWith("Relay") }
            val locks = scheduled.map { method -> method.getAnnotation(SchedulerLock::class.java) }

            locks.all { lock -> lock != null } shouldBe true
            locks.map { lock -> lock.name }.shouldContainExactlyInAnyOrder(
                "order-job:expire",
                "order-job:hold",
                "order-job:reconcile",
                "order-job:reconcile-closed-payments",
                "order-job:reconcile-transactions",
                "order-job:reconcile-settlements",
                "order-job:purge",
                "order-job:purge-coupon-commands",
                "order-job:purge-checkouts",
                "order-job:purge-product-events",
            )
            locks.forEach { lock ->
                (Duration.parse(lock.lockAtMostFor) >= KEEP_ALIVE_MINIMUM) shouldBe true
                (Duration.parse(lock.lockAtMostFor) > Duration.parse(resolve(context, lock.lockAtLeastFor))) shouldBe
                    true
            }
            scheduled
                .filter { method ->
                    fixedDelayMillis(context, method.getAnnotation(Scheduled::class.java)) in 1L..SHORT_INTERVAL_MILLIS
                }.forEach { method ->
                    val lock = method.getAnnotation(SchedulerLock::class.java)
                    (Duration.parse(lock.lockAtMostFor) <= SHORT_INTERVAL_MAXIMUM) shouldBe true
                }
        }
    }

    private fun resolve(context: ConfigurableApplicationContext, value: String): String {
        return context.environment.resolvePlaceholders(value)
    }

    private fun fixedDelayMillis(context: ConfigurableApplicationContext, scheduled: Scheduled): Long {
        if (scheduled.fixedDelayString.isBlank()) {
            return scheduled.fixedDelay
        }
        return Duration.parse(resolve(context, scheduled.fixedDelayString)).toMillis()
    }

    private companion object {
        val KEEP_ALIVE_MINIMUM: Duration = Duration.ofSeconds(30)
        const val SHORT_INTERVAL_MILLIS = 10_000L
        val SHORT_INTERVAL_MAXIMUM: Duration = Duration.ofMinutes(1)
    }
}
