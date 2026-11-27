package com.daon.commerce.catalog.indexing.application.port

interface ProductEventConsumerPort {
    fun pause()

    fun resume()
}
