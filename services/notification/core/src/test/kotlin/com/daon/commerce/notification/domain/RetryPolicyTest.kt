package com.daon.commerce.notification.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class RetryPolicyTest :
    DescribeSpec({
        describe("발송 실패 뒤") {
            it("한도 직전까지는 다시 시도하고 한도에 닿으면 DEAD로 옮긴다") {
                RetryPolicy(maxAttempts = 5).afterFailure(attemptsSoFar = 3) shouldBe NotificationStatus.PENDING
                RetryPolicy(maxAttempts = 5).afterFailure(attemptsSoFar = 4) shouldBe NotificationStatus.DEAD
            }
            it("간격을 두 배씩 늘리고 64초에서 멈춘다") {
                val expected = listOf(1L, 2, 4, 8, 16, 32, 64, 64, 64).map { seconds -> Duration.ofSeconds(seconds) }
                (0..8).map { attempts -> RetryPolicy.backoff(attempts) } shouldBe expected
            }
        }

        describe("발송 기한") {
            val now = Instant.parse("2026-11-26T01:00:00Z")

            it("사건 뒤 30분이 지나면 기한이 지난 것이다") {
                RetryPolicy.isExpired(now.minus(Duration.ofMinutes(31)), now) shouldBe true
            }
            it("30분 안이면 아직 보낼 수 있다") {
                RetryPolicy.isExpired(now.minus(Duration.ofMinutes(29)), now) shouldBe false
            }
            it("사건 시각이 없으면 기한이 없다") {
                RetryPolicy.isExpired(null, now) shouldBe false
            }
        }
    })
