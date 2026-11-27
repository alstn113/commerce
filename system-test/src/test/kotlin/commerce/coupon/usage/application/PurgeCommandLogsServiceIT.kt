package commerce.coupon.usage.application

import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 끝난 사용 건의 명령 기록 정리. */
class PurgeCommandLogsServiceIT : AbstractIntegrationTest() {
    private val purge get() = Env.couponApp.getBean(PurgeCommandLogsService::class.java)
    private fun commands() = Env.couponDb.sql("SELECT COUNT(*) FROM coupon_usage_commands").query(Int::class.java).single()
    private fun usages() = Env.couponDb.sql("SELECT COUNT(*) FROM coupon_usages").query(Int::class.java).single()

    /** 쿠폰을 예약했다가 결제 없이 만료돼 해제까지 끝난 사용 건 하나 */
    private fun releasedUsage(user: Long) {
        val c = issued(template(), user)
        val o = orderOf(user, product(20_000) to 1)
        preparePayment(o, user, c)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        relayAll()
    }

    @Test
    fun `30일 지난 끝난 사용 건의 명령 기록만 지우고 사용 건 행과 최근 기록은 남긴다`() {
        releasedUsage(1)
        TestClock.advance(Duration.ofDays(31))
        releasedUsage(2) // 최근에 끝난 건
        commands() shouldBe 4 // reserve·release × 2

        purge() shouldBe 1
        commands() shouldBe 2
        usages() shouldBe 2 // 묘비·늦은 reserve 차단에 쓰이므로 남김
    }
}
