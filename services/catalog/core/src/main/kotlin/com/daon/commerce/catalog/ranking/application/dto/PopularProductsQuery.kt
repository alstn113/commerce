package com.daon.commerce.catalog.ranking.application.dto

data class PopularProductsQuery(val limit: Int) {
    companion object {
        const val DEFAULT_LIMIT = 20
        const val MAX_LIMIT = 50
    }
}
