package commerce.order.order.domain.service

/** 잠그기 전 거르기: 지금 재고 + 이전 대기 주문이 돌려줄 수량으로 요청 수량을 다 채울 수 있나. 최종 판정은 조건부 차감입니다. */
object StockAvailabilityPolicy {
    /** @param requested 상품 ID → 요청 수량, stock 상품 ID → 재고(없는 상품은 0), returning 상품 ID → 돌아올 수량 */
    fun canFulfill(requested: Map<Long, Int>, stock: Map<Long, Int>, returning: Map<Long, Int>): Boolean =
        requested.all { (productId, quantity) -> (stock[productId] ?: 0) + (returning[productId] ?: 0) >= quantity }
}
