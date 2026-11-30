package com.commerce.coupon.config

import com.commerce.coupon.CouponApplication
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
    fun `모든 스케줄러는 SchedulerLock이 있고 이름이 겹치지 않으며 최대 보유는 잠금 연장의 최소 30초 이상이고 최소 보유보다 길다`() {
        runDefinitionsOnly(CouponApplication::class.java).use { context ->
            val locks = context
                .backgroundTypes()
                .flatMap { type -> type.declaredMethods.toList() }
                .filter { method -> method.isAnnotationPresent(Scheduled::class.java) }
                .map { method -> method.getAnnotation(SchedulerLock::class.java) }

            locks.all { lock -> lock != null } shouldBe true
            locks.map { lock -> lock.name }.shouldContainExactlyInAnyOrder(
                "coupon-job:admit",
                "coupon-job:republish",
                "coupon-job:purge",
            )
            locks.forEach { lock ->
                (Duration.parse(lock.lockAtMostFor) >= KEEP_ALIVE_MINIMUM) shouldBe true
                (Duration.parse(lock.lockAtMostFor) > Duration.parse(lock.lockAtLeastFor)) shouldBe true
            }
        }
    }

    private companion object {
        val KEEP_ALIVE_MINIMUM: Duration = Duration.ofSeconds(30)
    }
}
