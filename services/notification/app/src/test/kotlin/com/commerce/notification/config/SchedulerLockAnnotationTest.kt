package com.commerce.notification.config

import com.commerce.notification.NotificationApplication
import com.commerce.support.backgroundTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.junit.jupiter.api.Test
import org.springframework.scheduling.annotation.Scheduled
import java.time.Duration

class SchedulerLockAnnotationTest {
    @Test
    fun `임대로 겹침을 막지 않는 발송 외 스케줄러는 SchedulerLock이 있고 최대 보유는 잠금 연장의 최소 30초 이상이며 최소 보유보다 길다`() {
        runDefinitionsOnly(NotificationApplication::class.java).use { context ->
            val locks = context
                .backgroundTypes()
                .flatMap { type -> type.declaredMethods.toList() }
                .filter { method -> method.isAnnotationPresent(Scheduled::class.java) }
                .filterNot { method -> method.name == "dispatch" }
                .map { method -> method.getAnnotation(SchedulerLock::class.java) }

            locks.all { lock -> lock != null } shouldBe true
            locks.map { lock -> lock.name }.shouldContainExactly("notification-job:purge")
            locks.forEach { lock ->
                (Duration.parse(lock.lockAtMostFor) >= Duration.ofSeconds(30)) shouldBe true
                (Duration.parse(lock.lockAtMostFor) > Duration.parse(lock.lockAtLeastFor)) shouldBe true
            }
        }
    }
}
