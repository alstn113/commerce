package commerce.coupon.application

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock

class EnterFirstComeServiceTest : DescribeSpec({
    describe("선착순 응모") {
        it("당첨됐는데 큐에 못 넣으면 Redis를 되돌리고 503으로 답한다(성공인데 쿠폰 없음을 만들지 않음)") {
            val gate = mockk<FirstComeGatePort>(relaxed = true) { every { enter(1, 7) } returns FirstComeGatePort.Entry.WON }
            val queue = mockk<IssueRequestPort> { every { publish(any()) } throws IllegalStateException("broker down") }
            val r = EnterFirstComeService(gate, queue, Clock.systemUTC())(1, 7)
            r.code shouldBe 503
            r.body["code"] shouldBe "QUEUE_UNAVAILABLE"
            verify { gate.undo(1, 7) }
        }
        it("판정(Redis)이 안 되면 DB로 대신 받지 않고 503으로 닫힌다") {
            val gate = mockk<FirstComeGatePort> { every { enter(any(), any()) } throws IllegalStateException("redis down") }
            val r = EnterFirstComeService(gate, mockk(), Clock.systemUTC())(1, 7)
            r.body["code"] shouldBe "GATE_UNAVAILABLE"
        }
    }
})
