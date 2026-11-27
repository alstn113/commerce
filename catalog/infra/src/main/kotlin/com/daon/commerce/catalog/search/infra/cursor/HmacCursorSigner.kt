package com.daon.commerce.catalog.search.infra.cursor

import com.daon.commerce.catalog.search.application.port.CursorSignerPort
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class HmacCursorSigner(secret: String) : CursorSignerPort {
    private val derivedKey = SecretKeySpec(derive(secret), ALGORITHM)

    override fun sign(payload: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(derivedKey)
        val signature = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signature)
    }

    private fun derive(secret: String): ByteArray {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM))
        return mac.doFinal(PURPOSE.toByteArray(Charsets.UTF_8))
    }

    companion object {
        private const val ALGORITHM = "HmacSHA256"
        private const val PURPOSE = "catalog-search-cursor-v1"
    }
}
