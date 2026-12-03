package com.commerce.display.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

@Configuration(proxyBeanMethods = false)
@EnableScheduling
// 왜: 키가 빠진 외부 설정에서 배치가 조용히 꺼지지 않게 기본은 켬(시험만 false로 끔)
@ConditionalOnProperty("display.jobs-enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig
