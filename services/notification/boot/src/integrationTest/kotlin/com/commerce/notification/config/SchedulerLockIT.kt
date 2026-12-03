package com.commerce.notification.config

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.notification.application.PurgeNotificationsService
import com.commerce.notification.presentation.scheduler.NotificationScheduler
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor
import net.javacrumbs.shedlock.core.LockConfiguration
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class SchedulerLockIT : NotificationIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    private val executor by lazy { DefaultLockingTaskExecutor(SchedulingConfig().lockProvider(dataSource)) }

    @Test
    fun `인스턴스 둘이 정리 배치를 동시에 돌려도 한 쪽만 정리한다`() {
        val purging = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val firstPurge = mockk<PurgeNotificationsService>()
        every { firstPurge() } answers {
            purging.countDown()
            finish.await(10, TimeUnit.SECONDS)
            0
        }
        val secondPurge = mockk<PurgeNotificationsService>(relaxed = true)
        val firstInstance = NotificationScheduler(mockk(relaxed = true), firstPurge)
        val secondInstance = NotificationScheduler(mockk(relaxed = true), secondPurge)

        val running = CompletableFuture.runAsync {
            executor.executeWithLock(Runnable { firstInstance.purge() }, purgeLock())
        }
        purging.await(10, TimeUnit.SECONDS) shouldBe true
        executor.executeWithLock(Runnable { secondInstance.purge() }, purgeLock())
        finish.countDown()
        running.get(10, TimeUnit.SECONDS)

        verify(exactly = 0) { secondPurge() }
    }

    private fun purgeLock(): LockConfiguration {
        val lock = NotificationScheduler::class.java.getMethod("purge").getAnnotation(SchedulerLock::class.java)
        return LockConfiguration(
            Instant.now(),
            lock.name,
            Duration.parse(lock.lockAtMostFor),
            Duration.parse(lock.lockAtLeastFor),
        )
    }
}
