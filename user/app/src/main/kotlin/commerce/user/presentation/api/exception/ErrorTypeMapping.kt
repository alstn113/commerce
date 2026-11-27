package commerce.user.presentation.api.exception

import commerce.user.application.exception.BaseException
import commerce.user.application.exception.EmailAlreadyUsedException
import commerce.user.application.exception.InvalidCredentialsException
import commerce.user.application.exception.PasswordTooLongException
import commerce.user.application.exception.UserNotFoundException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
        is EmailAlreadyUsedException -> ErrorType.EMAIL_ALREADY_USED
        is InvalidCredentialsException -> ErrorType.INVALID_CREDENTIALS
        is PasswordTooLongException -> ErrorType.PASSWORD_TOO_LONG
        is UserNotFoundException -> ErrorType.USER_NOT_FOUND
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
