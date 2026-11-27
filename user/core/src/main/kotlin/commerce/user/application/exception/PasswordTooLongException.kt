package commerce.user.application.exception

class PasswordTooLongException(maxBytes: Int) : BaseException("password longer than $maxBytes bytes")
