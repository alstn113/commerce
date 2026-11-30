package com.commerce.order.config

import com.commerce.order.OrderIntegrationTest
import com.commerce.support.consistently
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor
import net.javacrumbs.shedlock.core.LockConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class SchedulerLockIT : OrderIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    private val lockProvider by lazy { SchedulingConfig().lockProvider(dataSource) }

    private fun configOf(name: String, lockAtMostFor: Duration = Duration.ofMinutes(1)): LockConfiguration {
        return LockConfiguration(Instant.now(), name, lockAtMostFor, Duration.ZERO)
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
        val dead = withoutExtension.lock(configOf("crashed", lockAtMostFor = Duration.ofSeconds(2)))
        dead.isPresent shouldBe true

        withoutExtension.lock(configOf("crashed")).isPresent shouldBe false
        eventually {
            withoutExtension.lock(configOf("crashed")).isPresent shouldBe true
        }
    }

    @Test
    fun `lockAtMostFor보다 오래 도는 배치는 잠금이 연장돼 다른 노드가 시작하지 못하고 끝나면 풀린다`() {
        val executor = DefaultLockingTaskExecutor(lockProvider)
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val longRunning = CompletableFuture.runAsync {
            executor.executeWithLock(
                Runnable {
                    running.countDown()
                    finish.await(60, TimeUnit.SECONDS)
                },
                configOf("long", lockAtMostFor = KEEP_ALIVE_MINIMUM),
            )
        }
        running.await(10, TimeUnit.SECONDS) shouldBe true

        consistently(durationMillis = KEEP_ALIVE_MINIMUM.toMillis() + 5_000) {
            lockProvider.lock(configOf("long", lockAtMostFor = KEEP_ALIVE_MINIMUM)).isPresent shouldBe false
        }
        finish.countDown()
        longRunning.get(10, TimeUnit.SECONDS)

        lockProvider.lock(configOf("long")).isPresent shouldBe true
    }

    private companion object {
        val KEEP_ALIVE_MINIMUM: Duration = Duration.ofSeconds(30)
    }
}
