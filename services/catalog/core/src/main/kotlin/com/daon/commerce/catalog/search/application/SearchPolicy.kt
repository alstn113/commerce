package com.daon.commerce.catalog.search.application

import kotlin.math.ceil

data class SearchPolicy(val candidateMultiplier: Double) {
    fun candidatesFor(size: Int): Int {
        return ceil(size * candidateMultiplier).toInt().coerceIn(size, MAX_CANDIDATES)
    }

    companion object {
        const val MAX_CANDIDATES = 100
        const val FALLBACK_MIN_KEYWORD_LENGTH = 2
    }
}
