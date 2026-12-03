package com.commerce.notification.application.exception

import java.time.Duration

class MessageSendFailedException(message: String, val retryAfter: Duration = Duration.ZERO) : BaseException(message)
