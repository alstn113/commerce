package commerce.notification.infra.sender

import commerce.notification.application.exception.MessageSendFailedException
import commerce.notification.application.port.MessageSenderPort
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** 가짜 문자·푸시 업체: 다음 N번 실패, 장애를 주입할 수 있습니다. 같은 멱등키는 한 번만 발송. */
class FakeMessageSender : MessageSenderPort {
    data class Sent(val userId: Long, val message: String, val key: String)

    val sent = ConcurrentLinkedQueue<Sent>()
    val failNext = AtomicInteger()
    @Volatile var down = false

    fun reset() { sent.clear(); failNext.set(0); down = false }

    override fun send(userId: Long, message: String, idempotencyKey: String) {
        if (down || failNext.getAndUpdate { maxOf(0, it - 1) } > 0) throw MessageSendFailedException("vendor unavailable")
        if (sent.none { it.key == idempotencyKey }) sent.add(Sent(userId, message, idempotencyKey))
    }
}
