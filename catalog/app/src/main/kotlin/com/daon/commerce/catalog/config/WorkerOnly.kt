package com.daon.commerce.catalog.config

import org.springframework.context.annotation.Conditional

@Conditional(RoleCondition::class)
annotation class WorkerOnly
