package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.application.dto.SearchProductsQuery
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.domain.SearchCursor
import com.daon.commerce.catalog.search.domain.SearchSource
import java.util.Base64

object SearchCursorCodec {
    private const val SEPARATOR = "|"
    private const val PART_COUNT = 4

    fun hashOf(query: SearchProductsQuery): String {
        val canonical = listOf(query.keyword, query.category, query.minPrice, query.maxPrice, query.sort)
            .joinToString(separator = "\u0000")
        return Integer.toHexString(canonical.hashCode())
    }

    fun encode(cursor: SearchCursor): String {
        val text = listOf(cursor.source.name, cursor.queryHash, cursor.primary.orEmpty(), cursor.productId)
            .joinToString(separator = SEPARATOR)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    fun decode(
        text: String,
        expectedHash: String,
    ): SearchCursor {
        val parts = try {
            String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8).split(SEPARATOR, limit = PART_COUNT)
        } catch (exception: IllegalArgumentException) {
            throw InvalidCursorException("cursor is not valid base64", exception)
        }
        if (parts.size != PART_COUNT) {
            throw InvalidCursorException("cursor has an unexpected shape")
        }
        val source = SearchSource.entries.firstOrNull { candidate -> candidate.name == parts[0] }
            ?: throw InvalidCursorException("cursor has an unknown source")
        if (parts[1] != expectedHash) {
            throw InvalidCursorException("cursor belongs to a different query")
        }
        val productId = parts[3].toLongOrNull()?.takeIf { value -> value >= 1 }
            ?: throw InvalidCursorException("cursor has an invalid product id")
        return SearchCursor(
            source = source,
            queryHash = parts[1],
            primary = parts[2].ifEmpty { null },
            productId = productId,
        )
    }
}
