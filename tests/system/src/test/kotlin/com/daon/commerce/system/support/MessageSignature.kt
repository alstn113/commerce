package com.daon.commerce.system.support

import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object MessageSignature {
    const val HEADER = "x-internal-signature"

    fun of(
        secret: String,
        topic: String,
        key: String,
        value: String,
    ): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return HexFormat.of().formatHex(mac.doFinal("$topic\n$key\n$value".toByteArray(Charsets.UTF_8)))
    }
}
