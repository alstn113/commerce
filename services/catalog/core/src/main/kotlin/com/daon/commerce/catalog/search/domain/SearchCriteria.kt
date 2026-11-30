package com.daon.commerce.catalog.search.domain

data class SearchCriteria(
    val keyword: String?,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val sort: SearchSort,
) {
    fun accepts(price: Long): Boolean {
        return (minPrice == null || price >= minPrice) && (maxPrice == null || price <= maxPrice)
    }
}
