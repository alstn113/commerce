package com.commerce.display.config

import com.commerce.display.common.application.MonotonicClock
import com.commerce.display.common.infra.clock.SystemMonotonicClock
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class DisplayConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    @ConditionalOnMissingBean
    fun monotonicClock(): MonotonicClock {
        return SystemMonotonicClock()
    }
}
