package commerce.coupon.firstcome.application

import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.application.port.IssueRequestPublisher
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock

class EnterFirstComeServiceTest : DescribeSpec({
    val won = mockk<FirstComeGate> { every { enter(1, 7, any()) } returns FirstComeGate.Entry.WON }

    describe("선착순 응모: 202의 기준은 DB 접수 기록") {
        it("DB 접수가 되면 큐 발행이 실패해도 되돌리지 않고 202(재발행 배치가 메움)") {
            val queue = mockk<IssueRequestPublisher> { every { publish(any()) } throws IllegalStateException("ack timeout") }
            shouldNotThrowAny { EnterFirstComeService(won, mockk(relaxed = true), queue, Clock.systemUTC())(1, 7) }
            verify(exactly = 1) { queue.publish(any()) }
        }
        it("DB 접수가 안 되면 큐에 넣지 않고 503(자리는 남아 같은 사람의 재시도로 이어짐)") {
            val entries = mockk<FirstComeEntryRepository> { every { accept(any(), any(), any()) } throws IllegalStateException("db down") }
            val queue = mockk<IssueRequestPublisher>(relaxed = true)
            shouldThrow<EntryAcceptUnavailableException> { EnterFirstComeService(won, entries, queue, Clock.systemUTC())(1, 7) }
            verify(exactly = 0) { queue.publish(any()) }
        }
        it("판정(Redis)이 안 되면 DB로 대신 받지 않고 503으로 닫힌다") {
            val gate = mockk<FirstComeGate> { every { enter(any(), any(), any()) } throws IllegalStateException("redis down") }
            shouldThrow<FirstComeGateUnavailableException> { EnterFirstComeService(gate, mockk(), mockk(), Clock.systemUTC())(1, 7) }
        }
    }
})
