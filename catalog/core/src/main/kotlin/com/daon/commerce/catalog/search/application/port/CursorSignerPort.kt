package com.daon.commerce.catalog.search.application.port

interface CursorSignerPort {
    fun sign(payload: String): String
}
