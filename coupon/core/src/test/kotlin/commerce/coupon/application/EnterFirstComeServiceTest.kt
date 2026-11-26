package commerce.coupon.application

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.time.Clock

class EnterFirstComeServiceTest : DescribeSpec({
    describe("선착순 응모") {
        it("당첨됐는데 큐에 넣기가 실패해도 되돌리지 않고 접수로 답한다(결과는 '모름', 재발행 배치가 메움)") {
            val gate = mockk<FirstComeGatePort>(relaxed = true) { every { enter(1, 7, any()) } returns FirstComeGatePort.Entry.WON }
            val queue = mockk<IssueRequestPort> { every { publish(any()) } throws IllegalStateException("ack timeout") }
            val r = EnterFirstComeService(gate, queue, Clock.systemUTC())(1, 7)
            r.code shouldBe 202
        }
        it("판정(Redis)이 안 되면 DB로 대신 받지 않고 503으로 닫힌다") {
            val gate = mockk<FirstComeGatePort> { every { enter(any(), any(), any()) } throws IllegalStateException("redis down") }
            val r = EnterFirstComeService(gate, mockk(), Clock.systemUTC())(1, 7)
            r.body["code"] shouldBe "GATE_UNAVAILABLE"
        }
    }
})
