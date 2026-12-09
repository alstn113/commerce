package com.commerce.order.product.domain

data class Sku(
    val id: Long,
    val productId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val availableQuantity: Long,
    val status: SkuStatus,
    val productStatus: ProductStatus,
) {
    val isPurchasable: Boolean
        get() {
            return status == SkuStatus.ON_SALE && productStatus == ProductStatus.ON_SALE
        }

    val isAlive: Boolean
        get() {
            return status != SkuStatus.DELETED
        }

    fun optionSummary(optionNames: List<String>): String {
        return optionSummaryOf(
            optionNames = optionNames,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
        )
    }

    fun withProductStatus(newProductStatus: ProductStatus): Sku {
        return copy(productStatus = newProductStatus)
    }

    fun change(change: SkuChange): Sku {
        change.price?.let { newPrice -> require(newPrice in 1..Product.MAX_PRICE) }
        change.availableQuantity?.let { newStock -> require(newStock in 0..MAX_STOCK_INPUT) }
        return copy(
            price = change.price ?: price,
            status = change.status ?: status,
            availableQuantity = change.availableQuantity?.toLong() ?: availableQuantity,
        )
    }

    companion object {
        fun optionSummaryOf(optionNames: List<String>, firstOptionValue: String, secondOptionValue: String): String {
            val values = listOf(firstOptionValue, secondOptionValue)
            return optionNames
                .mapIndexed { index, optionName -> "$optionName: ${values[index]}" }
                .joinToString(OPTION_SEPARATOR)
        }

        const val MAX_ALIVE = 100
        const val MAX_TOTAL = 200
        const val MAX_STOCK_INPUT = 10_000_000
        const val MAX_OPTION_VALUE_LENGTH = 40
        const val NO_OPTION = ""
        const val NEW_ID = 0L
        private const val OPTION_SEPARATOR = " / "
    }
}
