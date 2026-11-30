package com.commerce.order

import org.hibernate.resource.jdbc.spi.StatementInspector

class SqlInterceptor : StatementInspector {
    private class Hook(val thread: Thread, val pattern: Regex, val action: () -> Unit)

    private class Recording(val thread: Thread, val pattern: Regex) {
        @Volatile var sql: String? = null
    }

    override fun inspect(sql: String?): String? {
        record(sql)
        val pending = hook ?: return sql
        val matches = sql != null && pending.thread == Thread.currentThread() && pending.pattern.containsMatchIn(sql)
        if (matches) {
            hook = null
            pending.action()
        }
        return sql
    }

    private fun record(sql: String?) {
        val pending = recording ?: return
        if (sql != null &&
            pending.sql == null &&
            pending.thread == Thread.currentThread() &&
            pending.pattern.containsMatchIn(sql)
        ) {
            pending.sql = sql
        }
    }

    companion object {
        const val PROPERTY = "spring.jpa.properties.hibernate.session_factory.statement_inspector"

        @Volatile
        private var hook: Hook? = null

        @Volatile
        private var recording: Recording? = null

        fun beforeNext(pattern: Regex, action: () -> Unit) {
            hook = Hook(
                thread = Thread.currentThread(),
                pattern = pattern,
                action = action,
            )
        }

        fun <T> recordingFirst(pattern: Regex, block: () -> T): Pair<T, String?> {
            val current = Recording(
                thread = Thread.currentThread(),
                pattern = pattern,
            )
            recording = current
            try {
                return block() to current.sql
            } finally {
                recording = null
            }
        }

        fun clear() {
            hook = null
            recording = null
        }
    }
}
