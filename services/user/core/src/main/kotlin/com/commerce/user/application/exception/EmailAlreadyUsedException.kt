package com.commerce.user.application.exception

class EmailAlreadyUsedException(cause: Throwable? = null) : BaseException("email already used", cause)
