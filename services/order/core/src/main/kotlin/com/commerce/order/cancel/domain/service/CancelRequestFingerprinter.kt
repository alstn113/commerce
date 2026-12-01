package com.commerce.order.cancel.domain.service

import java.security.MessageDigest
import java.util.HexFormat

object CancelRequestFingerprinter {
    fun fingerprint(quantities: Map<Long, Int>?): String {
        val canonical = quantities
            ?.toSortedMap()
            ?.entries
            ?.joinToString(separator = ",") { (itemId, quantity) -> "$itemId:$quantity" }
            ?: ALL
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }

    private const val ALL = "all"
}
