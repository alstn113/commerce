package com.daon.commerce.coupon.usage.application

interface MessageSigner {
    fun sign(topic: String, key: String, value: String): String

    companion object {
        const val SIGNATURE_HEADER = "x-internal-signature"
    }
}
