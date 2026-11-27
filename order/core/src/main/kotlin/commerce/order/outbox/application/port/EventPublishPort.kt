package commerce.order.outbox.application.port

import java.util.concurrent.CompletableFuture

interface EventPublishPort {
    /** 보내기만 하고 미래 값을 돌려줍니다. 브로커가 받으면 완료, 실패하면 예외로 완료. */
    fun publish(key: String, value: String): CompletableFuture<*>
}
