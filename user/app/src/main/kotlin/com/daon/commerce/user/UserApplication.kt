package com.daon.commerce.user

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class UserApplication

fun main(args: Array<String>) {
    runApplication<UserApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "user"))
    }
}
