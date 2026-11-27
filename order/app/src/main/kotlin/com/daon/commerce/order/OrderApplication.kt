package com.daon.commerce.order

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class OrderApplication

fun main(args: Array<String>) {
    runApplication<OrderApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "order"))
    }
}
