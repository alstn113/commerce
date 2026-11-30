package com.commerce.order

import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class CouponSimulatorIT : OrderIntegrationTest() {
    @Test
    fun `결과가 사라진 명령은 임대가 끝나면 다시 보내 시뮬레이터가 저장해 둔 결과로 닫는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAID"
        CouponSimulator.loseResults(1)

        relayCouponCommandsService() shouldBe 1

        eventually { couponStatus(userCouponId) shouldBe "USED" }
        outboxRows() shouldBe listOf(Triple("confirm", "SENDING", 1))
        TestClock.advance(Duration.ofSeconds(31))
        relayAll()
        outboxRows() shouldBe listOf(Triple("confirm", "DONE", 2))
        couponStatus(userCouponId) shouldBe "USED"
    }
}
