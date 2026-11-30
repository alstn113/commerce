package com.daon.commerce.coupon.config

import org.springframework.context.annotation.Conditional

@Conditional(RoleCondition::class)
annotation class WorkerOnly
