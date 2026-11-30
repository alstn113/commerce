package com.daon.commerce.display.viewing.application

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ViewingStatisticsTest :
    DescribeSpec({
        describe("서빙 카드 나이") {
            it("요청 때 본 나이 가운데 최대값을 내고 30초 동안 요청이 없으면 최대값에서 빠진다") {
                val monotonicClock = FakeMonotonicClock()
                val statistics = ViewingStatistics(monotonicClock)
                statistics.recordServedAge(1, Duration.ofSeconds(100))
                monotonicClock.advance(Duration.ofSeconds(20))
                statistics.recordServedAge(2, Duration.ofSeconds(10))

                statistics.maxServedAge() shouldBe Duration.ofSeconds(100)

                monotonicClock.advance(Duration.ofSeconds(10))
                statistics.maxServedAge() shouldBe Duration.ofSeconds(10)
                monotonicClock.advance(Duration.ofSeconds(20))
                statistics.maxServedAge() shouldBe Duration.ZERO
            }

            it("같은 지면을 다시 요청하면 마지막으로 본 나이로 바뀌고 제공을 멈추면 바로 지운다") {
                val statistics = ViewingStatistics(FakeMonotonicClock())
                statistics.recordServedAge(1, Duration.ofSeconds(100))
                statistics.recordServedAge(1, Duration.ofSeconds(5))

                statistics.maxServedAge() shouldBe Duration.ofSeconds(5)

                statistics.clearServedAge(1)
                statistics.maxServedAge() shouldBe Duration.ZERO
            }
        }
    })
