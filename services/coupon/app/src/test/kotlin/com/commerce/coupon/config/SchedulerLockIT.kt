package com.commerce.coupon.config

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.firstcome.application.AdmitWaitingRoomService
import com.commerce.coupon.firstcome.presentation.scheduler.FirstComeScheduler
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor
import net.javacrumbs.shedlock.core.LockConfiguration
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.lang.reflect.Method
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class SchedulerLockIT : CouponIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    private val executor by lazy { DefaultLockingTaskExecutor(SchedulingConfig().lockProvider(dataSource)) }

    @Test
    fun `worker 둘이 입장 배치를 동시에 돌려도 한 쪽만 입장시키고 최소 보유가 지나면 다른 쪽도 돈다`() {
        val admitting = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val firstAdmit = mockk<AdmitWaitingRoomService>()
        every { firstAdmit() } answers {
            admitting.countDown()
            finish.await(10, TimeUnit.SECONDS)
            0
        }
        val secondAdmit = mockk<AdmitWaitingRoomService>(relaxed = true)
        val firstWorker = FirstComeScheduler(mockk(relaxed = true), firstAdmit)
        val secondWorker = FirstComeScheduler(mockk(relaxed = true), secondAdmit)

        val running = CompletableFuture.runAsync {
            executor.executeWithLock(Runnable { firstWorker.admit() }, lockOf(ADMIT))
        }
        admitting.await(10, TimeUnit.SECONDS) shouldBe true
        executor.executeWithLock(Runnable { secondWorker.admit() }, lockOf(ADMIT))
        verify(exactly = 0) { secondAdmit() }
        finish.countDown()
        running.get(10, TimeUnit.SECONDS)

        eventually {
            executor.executeWithLock(Runnable { secondWorker.admit() }, lockOf(ADMIT))
            verify(atLeast = 1) { secondAdmit() }
        }
    }

    private fun lockOf(method: Method): LockConfiguration {
        val lock = method.getAnnotation(SchedulerLock::class.java)
        return LockConfiguration(
            Instant.now(),
            lock.name,
            Duration.parse(lock.lockAtMostFor),
            Duration.parse(lock.lockAtLeastFor),
        )
    }

    private companion object {
        val ADMIT: Method = FirstComeScheduler::class.java.getMethod("admit")
    }
}
