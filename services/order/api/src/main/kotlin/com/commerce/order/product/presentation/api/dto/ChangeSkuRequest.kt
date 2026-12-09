package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.domain.Product
import com.commerce.order.product.domain.Sku
import com.commerce.order.product.domain.SkuStatus
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero

data class ChangeSkuRequest(
    @field:Positive
    val expectedVersion: Long? = null,
    @field:Positive
    @field:Max(Product.MAX_PRICE)
    val price: Long? = null,
    val status: SkuStatus? = null,
    // 재고 입고·조정은 관리자가 절대값으로 정한다. SKU 행을 잠근 상품 변경 트랜잭션 안에서 쓰므로 주문 차감과 엇갈려 잃지 않는다
    @field:PositiveOrZero
    @field:Max(Sku.MAX_STOCK_INPUT.toLong())
    val stock: Int? = null,
) {
    fun toCommand(productId: Long, skuId: Long): ChangeSkuCommand {
        return ChangeSkuCommand(
            productId = productId,
            skuId = skuId,
            expectedVersion = expectedVersion,
            price = price,
            status = status,
            availableQuantity = stock,
        )
    }
}
