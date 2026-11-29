package com.daon.commerce.order.product.infra

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class SkuDecreaseStockIT : AbstractIntegrationTest() {
    @Autowired lateinit var skuRepository: SkuRepository

    @Test
    fun `재고보다 많은 수량은 차감하지 않고 false이며 재고는 그대로다`() {
        val skuId = skuOf(product(1_000, stock = 5))

        skuRepository.decreaseStock(skuId = skuId, quantity = 6) shouldBe false

        skuStock(skuId) shouldBe 5
    }

    @Test
    fun `재고와 같은 수량은 모두 차감하고 그다음 한 개는 false이며 재고는 0으로 남는다`() {
        val skuId = skuOf(product(1_000, stock = 5))

        skuRepository.decreaseStock(skuId = skuId, quantity = 5) shouldBe true
        skuRepository.decreaseStock(skuId = skuId, quantity = 1) shouldBe false

        skuStock(skuId) shouldBe 0
    }

    @Test
    fun `판매 중지된 상품은 재고가 있어도 차감하지 않는다`() {
        val productId = product(1_000, stock = 5)
        val skuId = skuOf(productId)
        changeProductService(ChangeProductCommand(productId = productId, status = ProductStatus.SUSPENDED))

        skuRepository.decreaseStock(skuId = skuId, quantity = 1) shouldBe false

        skuStock(skuId) shouldBe 5
    }

    @Test
    fun `판매 중지된 SKU는 같은 상품의 다른 SKU가 팔려도 재고가 있어도 차감하지 않는다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, stock = 5, firstOptionValue = "빨강"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "파랑"),
            ),
            optionNames = listOf("색상"),
        )
        val (red, blue) = created.skuIds
        changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = red, status = SkuStatus.SUSPENDED))

        skuRepository.decreaseStock(skuId = red, quantity = 1) shouldBe false
        skuRepository.decreaseStock(skuId = blue, quantity = 1) shouldBe true

        skuStock(red) shouldBe 5
        skuStock(blue) shouldBe 4
    }
}
