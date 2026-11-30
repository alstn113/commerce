package com.daon.commerce.order.product.application

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class PurgeProductEventsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var purgeProductEventsService: PurgeProductEventsService

    @Test
    fun `보관 기간이 지난 발행 완료 사건만 지우고 아직 나가지 않은 사건은 남긴다`() {
        val publishedProductId = product(10_000)
        val pendingProductId = product(20_000)
        relayProductEventsService() shouldBe 2
        orderDatabase
            .sql("UPDATE product_events SET status = 'PENDING' WHERE product_id = ?")
            .param(pendingProductId)
            .update()

        purgeProductEventsService() shouldBe 0
        TestClock.advance(PurgeProductEventsService.RETENTION.plus(Duration.ofMinutes(1)))
        purgeProductEventsService() shouldBe 1

        productEvents(publishedProductId).size shouldBe 0
        productEvents(pendingProductId).size shouldBe 1
    }
}
