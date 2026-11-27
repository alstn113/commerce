package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.DeleteProductCommand
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class DeleteProductServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var deleteProductService: DeleteProductService

    @Test
    fun `삭제는 행을 지우지 않고 DELETED 상태로 바꾸고 DELETED 사건을 남긴다`() {
        val productId = product(10_000)

        deleteProductService(DeleteProductCommand(productId))

        orderDatabase
            .sql("SELECT status FROM products WHERE id = ?")
            .param(productId)
            .query(String::class.java)
            .single() shouldBe "DELETED"
        productVersion(productId) shouldBe 2
        val deleted = productEvents(productId).last()
        deleted["type"].asString() shouldBe "PRODUCT_DELETED"
        deleted["version"].asLong() shouldBe 2
        deleted["data"]["status"].asString() shouldBe "DELETED"
        deleted["data"]["price"].asLong() shouldBe 10_000
    }

    @Test
    fun `이미 삭제했거나 없는 상품은 다시 삭제할 수 없고 사건도 늘지 않는다`() {
        val productId = product(10_000)
        deleteProductService(DeleteProductCommand(productId))

        shouldThrow<ProductNotFoundException> { deleteProductService(DeleteProductCommand(productId)) }
        shouldThrow<ProductNotFoundException> { deleteProductService(DeleteProductCommand(987_654)) }

        productEvents(productId).size shouldBe 2
    }
}
