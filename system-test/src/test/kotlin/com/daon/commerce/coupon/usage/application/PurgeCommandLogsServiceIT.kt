package com.daon.commerce.coupon.usage.application

import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class PurgeCommandLogsServiceIT : AbstractIntegrationTest() {
    private fun purgeCommandLogsService(): PurgeCommandLogsService {
        return Env.couponApp.getBean(PurgeCommandLogsService::class.java)
    }

    private fun commandCount(): Int {
        return Env.couponDatabase.sql("SELECT COUNT(*) FROM coupon_usage_commands").query(Int::class.java).single()
    }

    private fun usageCount(): Int {
        return Env.couponDatabase.sql("SELECT COUNT(*) FROM coupon_usages").query(Int::class.java).single()
    }

    private fun releaseUnpaidUsage(userId: Long) {
        val userCouponId = issued(template(), userId)
        val orderId = orderOf(userId, product(20_000) to 1)
        preparePaymentService(PreparePaymentCommand(orderId, userId, userCouponId))
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        relayAll()
    }

    @Test
    fun `30일 지난 끝난 사용 건의 명령 기록만 지우고 사용 건 행과 최근 기록은 남긴다`() {
        releaseUnpaidUsage(1)
        TestClock.advance(Duration.ofDays(31))
        releaseUnpaidUsage(2)
        commandCount() shouldBe 4

        purgeCommandLogsService()() shouldBe 1
        commandCount() shouldBe 2
        usageCount() shouldBe 2
    }
}
