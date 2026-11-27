package commerce.order.payment.domain.service

/**
 * 51 §5 부분 취소 안분. 수량별로 비례 할인액을 원 단위 내림하고, 남은 원은 소수 잔여가 큰 수량부터 1원씩(동률은 앞 수량부터).
 * 합계는 정확히 discount이고, 각 수량의 할인은 그 가격을 넘지 않습니다(내림 + 최대 1원 ≤ 올림 ≤ 가격).
 */
object DiscountAllocator {
    fun allocate(prices: List<Long>, discount: Long): List<Long> {
        val total = prices.sum()
        require(discount in 0..total) { "discount $discount > total $total" }
        if (discount == 0L) return prices.map { 0L }
        val result = prices.map { it * discount / total }.toMutableList()
        val remainder = prices.map { it * discount % total }
        var left = discount - result.sum()
        prices.indices.sortedWith(compareByDescending<Int> { remainder[it] }.thenBy { it }).forEach { i ->
            if (left > 0 && remainder[i] > 0) { result[i]++; left-- }
        }
        check(left == 0L)
        return result
    }
}
