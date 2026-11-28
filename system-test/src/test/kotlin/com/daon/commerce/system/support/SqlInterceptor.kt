package com.daon.commerce.system.support

import org.hibernate.resource.jdbc.spi.StatementInspector

class SqlInterceptor : StatementInspector {
    private class Hook(val thread: Thread, val pattern: Regex, val action: () -> Unit)

    override fun inspect(sql: String?): String? {
        val pending = hook ?: return sql
        val matches = sql != null && pending.thread == Thread.currentThread() && pending.pattern.containsMatchIn(sql)
        if (matches) {
            hook = null
            pending.action()
        }
        return sql
    }

    companion object {
        const val PROPERTY = "spring.jpa.properties.hibernate.session_factory.statement_inspector"

        @Volatile
        private var hook: Hook? = null

        fun beforeNext(pattern: Regex, action: () -> Unit) {
            hook = Hook(
                thread = Thread.currentThread(),
                pattern = pattern,
                action = action,
            )
        }

        fun clear() {
            hook = null
        }
    }
}
