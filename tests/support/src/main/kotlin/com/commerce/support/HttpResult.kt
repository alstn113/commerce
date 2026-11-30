package com.commerce.support

data class HttpResult(val status: Int, val body: Any?) {
    @Suppress("UNCHECKED_CAST")
    val map: Map<String, Any?>
        get() {
            return body as Map<String, Any?>
        }
}
