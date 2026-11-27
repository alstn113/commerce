package commerce.notification.application.port

interface MessageSenderPort {
    fun send(
        userId: Long,
        message: String,
        idempotencyKey: String,
    )
}
