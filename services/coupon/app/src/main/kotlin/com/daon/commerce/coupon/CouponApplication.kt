package com.daon.commerce.coupon

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class CouponApplication

fun main(args: Array<String>) {
    runApplication<CouponApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "coupon"))
    }
}
