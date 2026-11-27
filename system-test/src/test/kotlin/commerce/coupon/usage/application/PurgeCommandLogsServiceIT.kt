package commerce.coupon.usage.application

import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class PurgeCommandLogsServiceIT : AbstractIntegrationTest() {
    private fun purgeCommandLogsService(): PurgeCommandLogsService {
        return Env.couponApp.getBean(PurgeCommandLogsService::class.java)
    }

    private fun commandCount(): Int {
        return Env.couponDb.sql("SELECT COUNT(*) FROM coupon_usage_commands").query(Int::class.java).single()
    }

    private fun usageCount(): Int {
        return Env.couponDb.sql("SELECT COUNT(*) FROM coupon_usages").query(Int::class.java).single()
    }

    private fun releaseUnpaidUsage(userId: Long) {
        val userCouponId = issued(template(), userId)
        val orderId = orderOf(userId, product(20_000) to 1)
        preparePayment(orderId, userId, userCouponId)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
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
