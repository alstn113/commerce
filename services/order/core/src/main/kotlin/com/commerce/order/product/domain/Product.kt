package com.commerce.order.product.domain

data class Product(
    val id: Long,
    val name: String,
    val category: String,
    val price: Long,
    val optionNames: List<String>,
    val status: ProductStatus,
    val version: Long,
) {
    val isOnSale: Boolean
        get() {
            return status == ProductStatus.ON_SALE
        }

    val isDeleted: Boolean
        get() {
            return status == ProductStatus.DELETED
        }

    fun change(change: ProductChange): Product {
        check(!isDeleted) { "삭제된 상품은 바꿀 수 없습니다: $id" }
        change.name?.let { newName -> require(isValidName(newName)) }
        change.category?.let { newCategory ->
            require(newCategory.isNotBlank() && newCategory.length <= MAX_CATEGORY_LENGTH)
        }
        change.optionNames?.let { newOptionNames ->
            require(newOptionNames.size == optionNames.size)
            require(
                newOptionNames.all { optionName ->
                    optionName.isNotBlank() && optionName.length <= MAX_OPTION_NAME_LENGTH
                },
            )
        }
        return copy(
            name = change.name ?: name,
            category = change.category ?: category,
            optionNames = change.optionNames ?: optionNames,
            status = change.status ?: status,
        )
    }

    companion object {
        fun isValidName(name: String): Boolean {
            return name.isNotBlank() &&
                name.length <= MAX_NAME_LENGTH &&
                name.none { character -> character.isISOControl() }
        }

        const val MAX_NAME_LENGTH = 100
        const val NAME_WITHOUT_CONTROL_CHARACTERS = "\\P{Cc}*"
        const val MAX_PRICE = 100_000_000L
        const val MAX_CATEGORY_LENGTH = 40
        const val MAX_OPTION_NAME_LENGTH = 20
        const val MAX_OPTION_AXES = 2
        const val DEFAULT_CATEGORY = "uncategorized"
    }
}
