package commerce.order.product.application.port

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.
interface ProductRepository {
    fun create(name: String, price: Long, stock: Int): Long
    fun changePrice(productId: Long, price: Long)
    /** 재고가 충분할 때만 차감(선착순). */
    fun tryDecreaseStock(productId: Long, quantity: Int): Boolean
    fun increaseStock(productId: Long, quantity: Int)
    /** 여러 상품 행을 ID 순서로 한 번에 잠급니다(교착 방지: 잠금을 두 번에 나눠 잡으면 순서가 섞임). */
    fun lockAll(productIds: Collection<Long>)
    /** 잠그지 않고 읽은 재고(잠그기 전 거르기용). */
    fun stockOf(productIds: Collection<Long>): Map<Long, Int>
}
