package com.commerce.coupon.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("coupon.first-come")
data class FirstComeProperties(val localLimitPerSecond: Int = 2000)
