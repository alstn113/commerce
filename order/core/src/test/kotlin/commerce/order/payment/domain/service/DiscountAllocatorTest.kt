package commerce.order.payment.domain.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random

class DiscountAllocatorTest : DescribeSpec({
    describe("부분 취소 안분(51 §5)") {
        it("101원×3 + 1원×1에 50%면 합 152를 나누고 어느 수량도 가격을 넘지 않는다") {
            DiscountAllocator.allocate(listOf(101, 101, 101, 1), 152) shouldBe listOf(51L, 51L, 50L, 0L)
        }
        it("무작위 1,000건에서 합계는 정확히 할인액이고 각 수량 할인은 0 이상 가격 이하다") {
            val rnd = Random(42)
            repeat(1_000) {
                val prices = List(rnd.nextInt(1, 8)) { rnd.nextLong(1, 50_000) }
                val d = rnd.nextLong(0, prices.sum() + 1)
                val a = DiscountAllocator.allocate(prices, d)
                a.sum() shouldBe d
                prices.indices.all { a[it] in 0..prices[it] } shouldBe true
            }
        }
    }
})
