package commerce.order.application

import org.springframework.stereotype.Service

/** 게이트 값을 DB 재고로 덮어씁니다(1초마다, 한 대만). 처리 중인 주문 수만큼 잠깐 높게 잡히지만 DB가 최종 판정이라 초과 판매는 없음. */
@Service
class SyncStockGateService(private val products: ProductRepository, private val gate: StockGatePort) {
    operator fun invoke() { if (gate.enabled) gate.sync(products.allStocks()) }
}
