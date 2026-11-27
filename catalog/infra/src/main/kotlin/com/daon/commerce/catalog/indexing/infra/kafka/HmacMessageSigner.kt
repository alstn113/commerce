package com.daon.commerce.catalog.indexing.infra.kafka

import com.daon.commerce.catalog.indexing.application.port.MessageSignerPort
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class HmacMessageSigner(secret: String) : MessageSignerPort {
    private val secretKey = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM)

    override fun sign(
        topic: String,
        key: String,
        value: String,
    ): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(secretKey)
        val signature = mac.doFinal("$topic\n$key\n$value".toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(signature)
    }

    companion object {
        private const val ALGORITHM = "HmacSHA256"
    }
}
