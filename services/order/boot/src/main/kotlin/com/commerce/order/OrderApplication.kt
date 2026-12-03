package com.commerce.order

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class OrderApplication

fun main(args: Array<String>) {
    runApplication<OrderApplication>(*args)
}
