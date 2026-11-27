package com.daon.commerce.notification.infra.sender

import com.daon.commerce.notification.application.exception.MessageVendorUnavailableException
import com.daon.commerce.notification.application.port.MessageSenderPort
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component

@Component
class MessageVendorAdapter(
    private val messageVendorClient: MessageVendorClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
) : MessageSenderPort {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun send(
        userId: Long,
        message: String,
        idempotencyKey: String,
    ) {
        try {
            circuitBreaker.executeRunnable {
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
