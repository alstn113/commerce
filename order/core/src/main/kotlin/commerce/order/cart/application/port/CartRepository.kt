package commerce.order.cart.application.port

import commerce.order.cart.application.dto.CartLine

interface CartRepository {
    fun add(userId: Long, productId: Long, quantity: Int)
    fun setQuantity(userId: Long, productId: Long, quantity: Int)
    fun remove(userId: Long, productId: Long)
    /** 가격은 장바구니에 없고 항상 지금 상품 가격입니다. */
    fun lines(userId: Long): List<CartLine>
    /** 사용자의 장바구니 행을 잠그고 읽습니다. 같은 사용자의 "주문하기"가 동시에 오면 여기서 줄을 섭니다. */
    fun lockLines(userId: Long): List<CartLine>
    fun clear(userId: Long)
    /** 결제가 끝난 수량만 장바구니에서 뺍니다(0 이하면 삭제). */
    fun removePurchased(userId: Long, quantities: Map<Long, Int>)
}
