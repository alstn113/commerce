package com.commerce.notification.application.exception

import java.time.Duration

open class MessageSendFailedException(message: String, val retryAfter: Duration = Duration.ZERO) :
    BaseException(message)
