package commerce.notification.infra.sender

import commerce.notification.application.exception.MessageSendFailedException
import commerce.notification.application.port.MessageSenderPort
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class FakeMessageSender : MessageSenderPort {
    data class Sent(
        val userId: Long,
        val message: String,
        val idempotencyKey: String,
    )

    val sent = ConcurrentLinkedQueue<Sent>()
    val failNext = AtomicInteger()

    @Volatile
    var down = false

    fun reset() {
        sent.clear()
        failNext.set(0)
        down = false
    }

    override fun send(
        userId: Long,
        message: String,
        idempotencyKey: String,
    ) {
        if (down || failNext.getAndUpdate { remaining -> maxOf(0, remaining - 1) } > 0) {
            throw MessageSendFailedException("vendor unavailable")
        }
        if (sent.none { previous -> previous.idempotencyKey == idempotencyKey }) {
            sent.add(Sent(userId = userId, message = message, idempotencyKey = idempotencyKey))
        }
    }
}
