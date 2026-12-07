package com.commerce.notification.infra.sender

import com.commerce.notification.application.exception.MessageDeliveryUnknownException
import com.commerce.notification.application.exception.MessageSendFailedException
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

class FakeMessageVendorClient : MessageVendorClient {
    val sent = ConcurrentLinkedQueue<String>()

    @Volatile
    var down = false

    @Volatile
    var loseResponse = false

    fun reset() {
        sent.clear()
        down = false
        loseResponse = false
    }

    override fun send(userId: Long, message: String, idempotencyKey: String): String {
        if (down) {
            throw MessageSendFailedException("SES_THROTTLED")
        }
        val id = UUID.randomUUID().toString()
        sent.add(id)
        if (loseResponse) {
            throw MessageDeliveryUnknownException("SES_REQUEST_UNCONFIRMED")
        }
        return id
    }
}
