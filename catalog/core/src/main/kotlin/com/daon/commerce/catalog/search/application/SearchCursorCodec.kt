package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.application.dto.SearchProductsQuery
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.application.port.CursorSignerPort
import com.daon.commerce.catalog.search.domain.SearchCursor
import com.daon.commerce.catalog.search.domain.SearchSource
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.util.Base64

@Component
class SearchCursorCodec(private val cursorSignerPort: CursorSignerPort) {
    fun hashOf(query: SearchProductsQuery): String {
        val canonical = listOf(query.keyword, query.category, query.minPrice, query.maxPrice, query.sort)
            .joinToString(separator = "\u0000")
        return Integer.toHexString(canonical.hashCode())
    }

    fun encode(cursor: SearchCursor): String {
        val payload = listOf(cursor.source.name, cursor.queryHash, cursor.primary.orEmpty(), cursor.productId)
            .joinToString(separator = SEPARATOR)
        return "${base64Of(payload)}$SIGNATURE_SEPARATOR${cursorSignerPort.sign(payload)}"
    }

    fun decode(
        text: String,
        expectedHash: String,
    ): SearchCursor {
        val sections = text.split(SIGNATURE_SEPARATOR)
        if (sections.size != SECTION_COUNT) {
            throw InvalidCursorException("cursor has an unexpected shape")
        }
        val payload = try {
            String(Base64.getUrlDecoder().decode(sections[0]), Charsets.UTF_8)
        } catch (exception: IllegalArgumentException) {
            throw InvalidCursorException("cursor is not valid base64", exception)
        }
        val expectedSignature = cursorSignerPort.sign(payload).toByteArray(Charsets.UTF_8)
        if (!MessageDigest.isEqual(expectedSignature, sections[1].toByteArray(Charsets.UTF_8))) {
            throw InvalidCursorException("cursor signature is wrong")
        }
        val parts = payload.split(SEPARATOR, limit = PART_COUNT)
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

    private fun base64Of(text: String): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    companion object {
        private const val SEPARATOR = "|"
        private const val SIGNATURE_SEPARATOR = "."
        private const val PART_COUNT = 4
        private const val SECTION_COUNT = 2
    }
}
