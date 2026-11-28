package com.daon.commerce.display.config

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.common.infra.clock.SystemMonotonicClock
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class DisplayConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    @ConditionalOnMissingBean
    fun monotonicClockPort(): MonotonicClockPort {
        return SystemMonotonicClock()
    }
}
