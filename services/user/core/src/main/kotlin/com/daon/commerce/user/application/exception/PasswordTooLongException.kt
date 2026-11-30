package com.daon.commerce.user.application.exception

class PasswordTooLongException(maxBytes: Int) : BaseException("password longer than $maxBytes bytes")
