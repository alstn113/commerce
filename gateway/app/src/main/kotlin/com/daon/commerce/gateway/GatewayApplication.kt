package com.daon.commerce.gateway

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class GatewayApplication

fun main(args: Array<String>) {
    runApplication<GatewayApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "gateway"))
    }
}
