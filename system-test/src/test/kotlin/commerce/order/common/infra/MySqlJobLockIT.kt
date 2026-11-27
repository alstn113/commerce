package commerce.order.common.infra

import commerce.order.common.application.port.JobLockPort
import commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 한 대만 도는 배치: 누가 돌고 있으면 건너뛰고, 끝나면 다음 사람이 잡는다. */
class MySqlJobLockIT : AbstractIntegrationTest() {
    @Autowired lateinit var lock: JobLockPort

    @Test
    fun `같은 이름의 배치가 돌고 있으면 건너뛰고 끝난 뒤에는 다시 잡는다`() {
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val first = CompletableFuture.supplyAsync { lock.runAlone("t") { running.countDown(); finish.await(10, TimeUnit.SECONDS) } }
        running.await(10, TimeUnit.SECONDS)

        lock.runAlone("t") { error("두 번째는 돌면 안 됨") } shouldBe false
        lock.runAlone("other") {} shouldBe true // 이름이 다르면 상관없음

        finish.countDown()
        first.get(10, TimeUnit.SECONDS) shouldBe true
        lock.runAlone("t") {} shouldBe true
    }
}
