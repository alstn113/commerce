package commerce.order.application

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 장바구니 → 주문 PENDING. 가격은 이 순간 스냅샷, 재고는 조건부 차감(모자라면 전체 롤백).
 * - 장바구니는 비우지 않습니다: 결제가 실패·만료돼도 담아 둔 것이 남고, 결제 완료 때 산 수량만 뺍니다.
 * - 사용자당 결제 대기 주문은 하나: 다시 주문하면 이전 PENDING 주문을 바로 만료해 재고를 풉니다
 *   ("주문하기"를 여러 번 눌러 재고가 15분씩 묶이지 않게). 결제 중(PAYING)인 주문은 건드리지 않습니다.
 */
@Service
class PlaceOrderService(
    private val cart: CartRepository,
    private val products: ProductRepository,
    private val orders: OrderRepository,
    private val expiry: OrderExpiryHandler,
    private val policy: PaymentPolicy,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(userId: Long): Long {
        // 잠금 순서 장바구니 → 주문 → 상품. 장바구니 행 잠금이 같은 사용자의 동시 주문을 한 줄로 세웁니다
        // (READ COMMITTED에는 갭 잠금이 없어 "PENDING 주문 FOR UPDATE"만으로는 PENDING이 없을 때 아무것도 안 잠김).
        val lines = cart.lockLines(userId)
        if (lines.isEmpty()) throw ApiException(400, "CART_EMPTY")
        val now = clock.instant()
        val pending = orders.pendingIds(userId) // FOR UPDATE
        // 이전 주문의 재고 반환과 새 주문의 차감이 건드릴 상품 전부를 먼저 한 번에 잠급니다.
        // 나눠 잠그면 "P2 반환 → P1 차감"인 사용자와 "P1 → P2"인 사용자가 서로를 기다립니다.
        products.lockAll((pending.flatMap { id -> orders.activeUnits(id).map { it.productId } } + lines.map { it.productId }).toSortedSet())
        pending.forEach { expiry.expire(it, now, superseded = true) }
        lines.forEach { if (!products.tryDecreaseStock(it.productId, it.quantity)) throw ApiException(409, "OUT_OF_STOCK") }
        return orders.insert(userId, lines.sumOf { it.price * it.quantity }, now.plus(policy.payLimit), lines, now)
    }
}
