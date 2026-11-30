package com.daon.commerce.notification.application.exception

class MessageVendorUnavailableException(cause: Throwable) : BaseException("message vendor circuit open", cause)
