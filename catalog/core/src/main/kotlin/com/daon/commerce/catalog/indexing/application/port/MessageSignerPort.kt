package com.daon.commerce.catalog.indexing.application.port

interface MessageSignerPort {
    fun sign(
        topic: String,
        key: String,
        value: String,
    ): String
}
