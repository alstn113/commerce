package com.commerce.order.config

import com.commerce.order.OrderIntegrationTest
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor
import net.javacrumbs.shedlock.core.LockConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class SchedulerLockIT : OrderIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    private val lockProvider by lazy { SchedulingConfig().lockProvider(dataSource) }

    private fun configOf(name: String, lockAtMostFor: Duration = Duration.ofMinutes(1)): LockConfiguration {
        return LockConfiguration(Instant.now(), name, lockAtMostFor, Duration.ZERO)
    }

    // 왜: 잠금 만료는 DB 시계로 재서 시험이 시계를 못 움직이니 만료 시각을 앞당겨 그만큼 지난 것으로 만듦
    private fun passDatabaseTime(name: String, elapsed: Duration) {
        orderDatabase
            .sql("UPDATE shedlock SET lock_until = lock_until - INTERVAL ? SECOND WHERE name = ?")
            .params(elapsed.seconds, name)
            .update()
    }

    @Test
    fun `같은 이름의 배치가 돌고 있으면 건너뛰고 끝난 뒤에는 다시 잡으며 다른 이름은 막지 않는다`() {
        val executor = DefaultLockingTaskExecutor(lockProvider)
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val first = CompletableFuture.runAsync {
            executor.executeWithLock(
                Runnable {
                    running.countDown()
                    finish.await(10, TimeUnit.SECONDS)
                },
                configOf("t"),
            )
        }
        running.await(10, TimeUnit.SECONDS) shouldBe true

        var secondRan = false
        var otherRan = false
        executor.executeWithLock(Runnable { secondRan = true }, configOf("t"))
        executor.executeWithLock(Runnable { otherRan = true }, configOf("other"))
        finish.countDown()
        first.get(10, TimeUnit.SECONDS)
        var againRan = false
        executor.executeWithLock(Runnable { againRan = true }, configOf("t"))

        secondRan shouldBe false
        otherRan shouldBe true
        againRan shouldBe true
    }

    @Test
    fun `노드가 죽어 잠금을 풀지 못해도 lockAtMostFor가 지나면 다른 노드가 잡는다`() {
        val withoutExtension = SchedulingConfig().databaseLockProvider(dataSource)
        val dead = withoutExtension.lock(configOf("crashed", lockAtMostFor = LOCK_AT_MOST_FOR))
        dead.isPresent shouldBe true

        withoutExtension.lock(configOf("crashed")).isPresent shouldBe false
        passDatabaseTime("crashed", LOCK_AT_MOST_FOR)
        withoutExtension.lock(configOf("crashed")).isPresent shouldBe true
    }

    @Test
    fun `lockAtMostFor보다 오래 도는 배치는 잠금이 연장돼 다른 노드가 시작하지 못하고 끝나면 풀린다`() {
        val scheduledExtension = slot<Runnable>()
        val extensionDelayMillis = slot<Long>()
        val extender = mockk<ScheduledExecutorService>()
        every {
            extender.schedule(capture(scheduledExtension), capture(extensionDelayMillis), TimeUnit.MILLISECONDS)
        } returns mockk<ScheduledFuture<*>>(relaxed = true)
        val config = SchedulingConfig()
        val running = config.keepAliveLockProvider(dataSource, extender).lock(configOf("long", LOCK_AT_MOST_FOR))
        running.isPresent shouldBe true
        extensionDelayMillis.captured shouldBeLessThanOrEqualTo LOCK_AT_MOST_FOR.dividedBy(2).toMillis()
        val otherNode = config.databaseLockProvider(dataSource)

        passDatabaseTime("long", LOCK_AT_MOST_FOR.minusSeconds(5))
        scheduledExtension.captured.run()
        passDatabaseTime("long", LOCK_AT_MOST_FOR.minusSeconds(5))

        otherNode.lock(configOf("long")).isPresent shouldBe false
        running.get().unlock()
        otherNode.lock(configOf("long")).isPresent shouldBe true
    }

    private companion object {
        val LOCK_AT_MOST_FOR: Duration = Duration.ofSeconds(30)
    }
}
