package com.commerce.notification.infra.sender

import com.commerce.notification.application.MessageSender
import com.commerce.notification.application.exception.MessageVendorUnavailableException
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class MessageVendorAdapter(
    private val messageVendorClient: MessageVendorClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
) : MessageSender {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun send(userId: Long, message: String, idempotencyKey: String): String {
        try {
            return circuitBreaker.executeSupplier {
                messageVendorClient.send(
                    userId = userId,
                    message = message,
                    idempotencyKey = idempotencyKey,
                )
            }
        } catch (exception: CallNotPermittedException) {
            throw MessageVendorUnavailableException(exception)
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "message-vendor"
    }
}
