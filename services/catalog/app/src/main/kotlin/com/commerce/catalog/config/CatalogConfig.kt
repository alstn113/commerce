package com.commerce.catalog.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class CatalogConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }
}
