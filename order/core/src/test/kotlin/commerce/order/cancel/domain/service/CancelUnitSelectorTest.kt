package commerce.order.cancel.domain.service

import commerce.order.order.domain.OrderUnit
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class CancelUnitSelectorTest : DescribeSpec({
    val active = listOf(OrderUnit(1, 10, 100, 5_000, 4_000), OrderUnit(2, 10, 100, 5_000, 4_000), OrderUnit(3, 20, 200, 3_000, 3_000))

    describe("취소할 수량 고르기") {
        it("수량을 정하지 않으면 남은 전체를 고른다") { CancelUnitSelector.select(active, null) shouldBe active }
        it("품목마다 뒤 수량부터 고른다") {
            CancelUnitSelector.select(active, mapOf(10L to 1, 20L to 1))!!.map { it.id } shouldBe listOf(2L, 3L)
        }
        it("남은 수량보다 많이 고르면 null이다") { CancelUnitSelector.select(active, mapOf(10L to 3)).shouldBeNull() }
        it("0 이하를 고르면 null이다") { CancelUnitSelector.select(active, mapOf(10L to 0)).shouldBeNull() }
        it("없는 품목을 고르면 null이다") { CancelUnitSelector.select(active, mapOf(99L to 1)).shouldBeNull() }
    }
})
