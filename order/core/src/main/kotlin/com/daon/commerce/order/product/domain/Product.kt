package com.daon.commerce.order.product.domain

data class Product(
    val id: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Int,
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
        change.name?.let { newName -> require(newName.isNotBlank() && newName.length <= MAX_NAME_LENGTH) }
        change.category?.let { newCategory ->
            require(newCategory.isNotBlank() && newCategory.length <= MAX_CATEGORY_LENGTH)
        }
        change.price?.let { newPrice -> require(newPrice > 0) }
        return copy(
            name = change.name ?: name,
            category = change.category ?: category,
            price = change.price ?: price,
            status = change.status ?: status,
        )
    }

    companion object {
        const val MAX_NAME_LENGTH = 100
        const val MAX_CATEGORY_LENGTH = 40
        const val DEFAULT_CATEGORY = "uncategorized"
    }
}
