package com.commerce.display.config

import com.commerce.display.viewing.application.ViewingPolicy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class ViewingConfig {
    @Bean
    fun viewingPolicy(viewingProperties: ViewingProperties): ViewingPolicy {
        val cache = viewingProperties.cache
        return ViewingPolicy(
            softTtl = cache.softTtl,
            softJitter = cache.softJitter,
            maxCardAge = cache.maxCardAge,
            maxSoldOutAge = cache.maxSoldOutAge,
            assemblyDeadline = cache.assemblyDeadline,
            failurePause = cache.failurePause,
            attemptGap = cache.attemptGap,
            queueCapacity = cache.queueCapacity,
            chunkSize = cache.chunkSize,
            headLease = viewingProperties.head.lease,
            maxResponseMaxAge = cache.maxAge,
            primeAhead = cache.primeAhead,
        )
    }
}
