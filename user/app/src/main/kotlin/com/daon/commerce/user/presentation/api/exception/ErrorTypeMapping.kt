package com.daon.commerce.user.presentation.api.exception

import com.daon.commerce.user.application.exception.BaseException
import com.daon.commerce.user.application.exception.EmailAlreadyUsedException
import com.daon.commerce.user.application.exception.InvalidCredentialsException
import com.daon.commerce.user.application.exception.PasswordTooLongException
import com.daon.commerce.user.application.exception.UserNotFoundException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is EmailAlreadyUsedException -> ErrorType.EMAIL_ALREADY_USED
        is InvalidCredentialsException -> ErrorType.INVALID_CREDENTIALS
        is PasswordTooLongException -> ErrorType.PASSWORD_TOO_LONG
        is UserNotFoundException -> ErrorType.USER_NOT_FOUND
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
