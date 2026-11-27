package com.daon.commerce.order.outbox.application.port

interface MessageSignerPort {
    fun sign(
        topic: String,
        key: String,
        value: String,
    ): String

    companion object {
        const val SIGNATURE_HEADER = "x-internal-signature"
    }
}
