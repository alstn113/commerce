package com.daon.commerce.catalog.search.application

class FakeCursorSigner(private val secret: String) : CursorSigner {
    override fun sign(payload: String): String {
        return "$secret-${payload.hashCode()}"
    }
}
