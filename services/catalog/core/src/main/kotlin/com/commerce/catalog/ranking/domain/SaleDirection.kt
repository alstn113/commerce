package com.commerce.catalog.ranking.domain

enum class SaleDirection(val sign: Int) {
    SOLD(1),
    CANCELED(-1),
}
