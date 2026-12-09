package com.commerce.order.common.infra.metrics

enum class BacklogPipeline(val tag: String, val queries: List<String>, val idleWhenEmpty: Boolean = true) {
    COUPON_COMMAND(
        tag = "coupon-command",
        queries = listOf(
            "SELECT created_at FROM coupon_usage_commands FORCE INDEX (idx_coupon_usage_commands_status_id) WHERE status = 'PENDING' ORDER BY id LIMIT 1",
            "SELECT created_at FROM coupon_usage_commands FORCE INDEX (idx_coupon_usage_commands_status_id) WHERE status = 'SENDING' ORDER BY id LIMIT 1",
        ),
    ),
    ORDER_EVENT(
        tag = "order-event",
        queries = listOf(
            """
            SELECT created_at FROM order_outbox_events FORCE INDEX (idx_order_outbox_events_status_id)
            WHERE status = 'PENDING' ORDER BY id LIMIT 1
            """.trimIndent(),
            """
            SELECT created_at FROM order_outbox_events FORCE INDEX (idx_order_outbox_events_status_id)
            WHERE status = 'SENDING' ORDER BY id LIMIT 1
            """.trimIndent(),
        ),
    ),
    PAYMENT_RECHECK(
        tag = "payment-recheck",
        queries = listOf(
            """
            SELECT updated_at FROM payment_attempts FORCE INDEX (idx_payment_attempts_status_updated_at)
            WHERE status = 'PAYING' ORDER BY updated_at LIMIT 1
            """.trimIndent(),
            """
            SELECT updated_at FROM payment_attempts FORCE INDEX (idx_payment_attempts_status_updated_at)
            WHERE status = 'UNKNOWN' ORDER BY updated_at LIMIT 1
            """.trimIndent(),
        ),
    ),
    RECONCILE(
        tag = "reconcile",
        queries = listOf(
            """
            SELECT window_to FROM reconciliation_runs
            WHERE kind = 'TRANSACTION' AND finished_at IS NOT NULL
            ORDER BY window_to DESC LIMIT 1
            """.trimIndent(),
        ),
        idleWhenEmpty = false,
    ),
}
