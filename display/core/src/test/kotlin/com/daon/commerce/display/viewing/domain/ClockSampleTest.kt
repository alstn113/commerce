package com.daon.commerce.display.viewing.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class ClockSampleTest :
    DescribeSpec({
        val databaseNow: Instant = Instant.parse("2026-12-01T00:00:00Z")

        fun sampleOf(sentOffsetMillis: Long, receivedOffsetMillis: Long): ClockSample {
            return ClockSample(
                sentAt = databaseNow.plusMillis(sentOffsetMillis),
                receivedAt = databaseNow.plusMillis(receivedOffsetMillis),
                databaseNow = databaseNow,
            )
        }

        describe("시계 오차 범위") {
            it("시계가 0.9초 빠르고 DB 왕복이 150ms여도 응답 수신 시각 기준 1.05초가 아니라 범위의 가장 가까운 값 0.85초다") {
                val sample = sampleOf(sentOffsetMillis = 850, receivedOffsetMillis = 1_050)

                sample.nearestOffset() shouldBe Duration.ofMillis(850)
            }

            it("범위가 0을 지나면 어느 방향의 오차인지 알 수 없어 0이다") {
                sampleOf(sentOffsetMillis = -100, receivedOffsetMillis = 150).nearestOffset() shouldBe Duration.ZERO
            }

            it("시계가 지연보다 훨씬 느리거나 빠르면 범위 전체가 한쪽이라 가까운 끝이 오차다") {
                sampleOf(sentOffsetMillis = 1_150, receivedOffsetMillis = 1_300).nearestOffset() shouldBe
                    Duration.ofMillis(1_150)
                sampleOf(sentOffsetMillis = -1_300, receivedOffsetMillis = -1_150).nearestOffset() shouldBe
                    Duration.ofMillis(-1_150)
            }

            it("시계가 1.05초 느려도 150ms 지연에 가려지는 범위면 허용 안쪽으로 본다") {
                sampleOf(sentOffsetMillis = -1_100, receivedOffsetMillis = -950).nearestOffset() shouldBe
                    Duration.ofMillis(-950)
            }
        }
    })
