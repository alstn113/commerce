package com.daon.commerce.display

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class DisplayApplication

fun main(args: Array<String>) {
    runApplication<DisplayApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "display"))
    }
}
