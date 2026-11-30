package com.commerce.order.config

import com.commerce.order.OrderApplication
import com.commerce.support.backgroundTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.junit.jupiter.api.Test
import org.springframework.scheduling.annotation.Scheduled
import java.time.Duration

class SchedulerLockAnnotationTest {
    @Test
    fun `릴레이가 아닌 모든 스케줄러는 SchedulerLock이 있고 이름이 겹치지 않으며 최대 보유가 최소 보유보다 길다`() {
        runDefinitionsOnly(OrderApplication::class.java).use { context ->
            val locks = context
                .backgroundTypes()
                .flatMap { type -> type.declaredMethods.toList() }
                .filter { method -> method.isAnnotationPresent(Scheduled::class.java) }
                .filterNot { method -> method.declaringClass.simpleName.startsWith("Relay") }
                .map { method -> method.getAnnotation(SchedulerLock::class.java) }

            locks.all { lock -> lock != null } shouldBe true
            locks.map { lock -> lock.name }.shouldContainExactlyInAnyOrder(
                "order-job:expire",
                "order-job:hold",
                "order-job:reconcile",
                "order-job:reconcile-transactions",
                "order-job:reconcile-settlements",
                "order-job:purge",
                "order-job:purge-coupon-commands",
                "order-job:purge-product-events",
            )
            locks.forEach { lock ->
                (Duration.parse(lock.lockAtMostFor) > Duration.parse(lock.lockAtLeastFor)) shouldBe true
            }
        }
    }
}
