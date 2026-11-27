package com.daon.commerce.order.config

import org.springframework.context.annotation.Conditional

@Conditional(RoleCondition::class)
annotation class WorkerOnly
