package com.daon.commerce.catalog.config

import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Condition
import org.springframework.context.annotation.ConditionContext
import org.springframework.core.type.AnnotatedTypeMetadata

class RoleCondition : Condition {
    override fun matches(
        context: ConditionContext,
        metadata: AnnotatedTypeMetadata,
    ): Boolean {
        val role = Binder
            .get(context.environment)
            .bind("commerce.role", CommerceRole::class.java)
            .orElse(CommerceRole.ALL)
        val required = if (metadata.isAnnotated(WorkerOnly::class.java.name)) CommerceRole.WORKER else CommerceRole.API
        return role == CommerceRole.ALL || role == required
    }
}
