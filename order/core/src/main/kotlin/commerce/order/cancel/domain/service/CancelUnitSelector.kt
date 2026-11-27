package commerce.order.cancel.domain.service

import commerce.order.order.domain.OrderUnit

/** 취소할 수량 고르기. 품목마다 뒤 수량부터(어느 수량이든 저장된 실결제액을 환불하므로 결과는 같음). */
object CancelUnitSelector {
    /**
     * @param quantities itemId → 취소 수량. null이면 남은 전체.
     * @return 고른 수량. 수량이 0 이하이거나 남은 수량보다 많으면 null
     */
    fun select(active: List<OrderUnit>, quantities: Map<Long, Int>?): List<OrderUnit>? {
        if (quantities == null) return active
        return quantities.flatMap { (itemId, quantity) ->
            val units = active.filter { it.itemId == itemId }
            if (quantity <= 0 || units.size < quantity) return null
            units.takeLast(quantity)
        }
    }
}
