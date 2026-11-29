package com.daon.commerce.catalog.search.application

interface CursorSigner {
    fun sign(payload: String): String
}
