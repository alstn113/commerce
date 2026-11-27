package com.daon.commerce.order.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

@Configuration
@WorkerOnly
@EnableScheduling
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class SchedulingConfig
