package com.daon.commerce.coupon.firstcome.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class WaitingRoomPolicyTest :
    DescribeSpec({
        val waitingRoomPolicy = WaitingRoomPolicy(admitPerSecond = 100, passFor = Duration.ofSeconds(60))

        describe("대기 안내") {
            it("예상 대기는 순번을 초당 입장 수로 나눈 초다") {
                waitingRoomPolicy.etaSeconds(rank = 1_050) shouldBe 10
            }
            it("초당 입장 수가 0이어도 1로 보고 나눈다") {
                val zeroRatePolicy = WaitingRoomPolicy(admitPerSecond = 0, passFor = Duration.ofSeconds(60))
                zeroRatePolicy.etaSeconds(rank = 5) shouldBe 5
            }
            it("다시 물어볼 간격은 예상 대기의 절반이고 1초에서 10초 사이다") {
                waitingRoomPolicy.pollAfterMillis(etaSeconds = 0) shouldBe 1_000
                waitingRoomPolicy.pollAfterMillis(etaSeconds = 6) shouldBe 3_000
                waitingRoomPolicy.pollAfterMillis(etaSeconds = 100) shouldBe 10_000
            }
            it("입장권 남은 시간은 초로 올림한다") {
                waitingRoomPolicy.passSeconds(remainingMillis = 999) shouldBe 1
                waitingRoomPolicy.passSeconds(remainingMillis = 1_000) shouldBe 1
                waitingRoomPolicy.passSeconds(remainingMillis = 0) shouldBe 0
            }
        }
    })
