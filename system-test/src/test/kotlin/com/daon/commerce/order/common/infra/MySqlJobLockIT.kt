package com.daon.commerce.order.common.infra

import com.daon.commerce.order.common.application.port.JobLockPort
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MySqlJobLockIT : AbstractIntegrationTest() {
    @Autowired lateinit var jobLockPort: JobLockPort

    @Test
    fun `같은 이름의 배치가 돌고 있으면 건너뛰고 끝난 뒤에는 다시 잡는다`() {
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val first = CompletableFuture.supplyAsync {
            jobLockPort.runAlone("t") {
                running.countDown()
                finish.await(10, TimeUnit.SECONDS)
            }
        }
        running.await(10, TimeUnit.SECONDS)

        jobLockPort.runAlone("t") { error("두 번째는 돌면 안 됨") } shouldBe false
        jobLockPort.runAlone("other") {} shouldBe true

        finish.countDown()
        first.get(10, TimeUnit.SECONDS) shouldBe true
        jobLockPort.runAlone("t") {} shouldBe true
    }
}
