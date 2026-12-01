package com.commerce.coupon.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("coupon.first-come")
data class FirstComeProperties(
    val admitPerSecond: Int = 500,
    val passSeconds: Long = 60,
    val localLimitPerSecond: Int = 2000,
)
