package com.daon.commerce.display.viewing.infra.order

class OrderDisplayCallException(val kind: OrderLookupKind, message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)
