package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.application.exception.ProductSourceUnavailableException
import com.daon.commerce.display.viewing.application.port.ProductCardPort
import com.daon.commerce.display.viewing.domain.ProductCard
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FakeProductCardPort : ProductCardPort {
    val cards = mutableMapOf<Long, ProductCard>()
    val calls = CopyOnWriteArrayList<List<Long>>()

    @Volatile var failOnCall: Int? = null

    @Volatile var entered: CountDownLatch? = null

    @Volatile var gate: CountDownLatch? = null

    override fun lookup(productIds: List<Long>): List<ProductCard> {
        calls += productIds
        entered?.countDown()
        gate?.await(GATE_SECONDS, TimeUnit.SECONDS)
        if (failOnCall == calls.size) {
            throw ProductSourceUnavailableException("order is down")
        }
        return productIds.mapNotNull { productId -> cards[productId] }
    }

    fun onSale(productId: Long, purchasable: Boolean = true) {
        cards[productId] = ProductCard(
            productId = productId,
            name = "상품 $productId",
            price = PRICE,
            onSale = true,
            purchasable = purchasable,
        )
    }

    companion object {
        private const val PRICE = 10_000L
        private const val GATE_SECONDS = 10L
    }
}
