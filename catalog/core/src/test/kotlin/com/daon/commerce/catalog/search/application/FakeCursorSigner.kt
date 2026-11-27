package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.application.port.CursorSignerPort

class FakeCursorSigner(private val secret: String) : CursorSignerPort {
    override fun sign(payload: String): String {
        return "$secret-${payload.hashCode()}"
    }
}
