package com.commerce.notification.application.exception

import java.time.Duration

class MessageRateLimitedException(message: String, retryAfter: Duration) :
    MessageSendFailedException(message, retryAfter)
