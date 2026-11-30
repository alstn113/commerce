package com.commerce.user.application.exception

class UserNotFoundException(userId: Long) : BaseException("user $userId not found")
