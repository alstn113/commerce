package com.daon.commerce.notification.infra.sender

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FakeMessageVendorClientTest :
    DescribeSpec({
        describe("send") {
            it("같은 멱등키로 동시에 보내도 한 번만 기록한다") {
                val client = FakeMessageVendorClient()
                val start = CountDownLatch(1)
                val pool = Executors.newFixedThreadPool(THREADS)

                val futures = List(THREADS) {
                    pool.submit {
                        start.await()
                        client.send(userId = 1, message = "안내", idempotencyKey = "same-key")
                    }
                }
                start.countDown()
                futures.forEach { future -> future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
                pool.shutdown()

                client.sent.size shouldBe 1
            }
        }
    }) {
    private companion object {
        const val THREADS = 16
        const val TIMEOUT_SECONDS = 10L
    }
}
