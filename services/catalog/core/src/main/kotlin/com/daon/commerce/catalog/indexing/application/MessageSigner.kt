package com.daon.commerce.catalog.indexing.application

interface MessageSigner {
    fun sign(topic: String, key: String, value: String): String
}
