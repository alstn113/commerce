package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random

class DiscountAllocatorTest : FunSpec({
    test("51 예시: 101원×3 + 1원×1, 50% → 합 152, 각 수량 할인 ≤ 가격") {
        DiscountAllocator.allocate(listOf(101, 101, 101, 1), 152) shouldBe listOf(51L, 51L, 50L, 0L)
    }
    test("무작위 1,000건: 합계는 정확히 할인액, 어느 수량도 가격을 넘지 않음") {
        val rnd = Random(42)
        repeat(1_000) {
            val prices = List(rnd.nextInt(1, 8)) { rnd.nextLong(1, 50_000) }
            val d = rnd.nextLong(0, prices.sum() + 1)
            val a = DiscountAllocator.allocate(prices, d)
            a.sum() shouldBe d
            prices.indices.all { a[it] in 0..prices[it] } shouldBe true
        }
    }
})
