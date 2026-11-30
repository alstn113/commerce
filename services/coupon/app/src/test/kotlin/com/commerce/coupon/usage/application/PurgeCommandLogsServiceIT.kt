package com.commerce.coupon.usage.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.commerce.coupon.usage.application.dto.UsageOutcome
import com.commerce.coupon.usage.domain.CommandSequence
import com.commerce.coupon.usage.domain.ReleaseReason
import com.commerce.support.Containers
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class PurgeCommandLogsServiceIT : CouponIntegrationTest() {
    private fun purgeCommandLogsService(): PurgeCommandLogsService {
        return applicationContext.getBean(PurgeCommandLogsService::class.java)
    }

    private fun commandCount(): Int {
        return couponDatabase.sql("SELECT COUNT(*) FROM coupon_usage_commands").query(Int::class.java).single()
    }

    private fun usageCount(): Int {
        return couponDatabase.sql("SELECT COUNT(*) FROM coupon_usages").query(Int::class.java).single()
    }

    private fun releaseUnpaidUsage(userId: Long) {
        val userCouponId = issued(template(), userId)
        val reserved = coupon.post(
            path = "/internal/v1/coupons/$userCouponId/reserve",
            body = mapOf(
                "orderId" to userId,
                "paymentAttemptId" to "attempt-$userId",
                "userId" to userId,
                "finalOrderAmount" to 20_000,
            ),
        )
        val released = applicationContext
            .getBean(ReleaseUsageService::class.java)(
            ReleaseUsageCommand(
                usageId = reserved.map["usageId"] as String,
                reason = ReleaseReason.EXPIRED_UNPAID,
                sequence = CommandSequence.FINISH,
            ),
        )
        released.outcome shouldBe UsageOutcome.RELEASED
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
