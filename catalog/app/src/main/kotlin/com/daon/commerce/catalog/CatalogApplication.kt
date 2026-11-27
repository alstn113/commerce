package com.daon.commerce.catalog

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class CatalogApplication

fun main(args: Array<String>) {
    runApplication<CatalogApplication>(*args) {
        setDefaultProperties(mapOf("spring.config.name" to "catalog"))
    }
}
