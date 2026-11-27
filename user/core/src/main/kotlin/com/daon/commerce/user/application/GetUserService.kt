package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.UserQuery
import com.daon.commerce.user.application.dto.UserResult
import com.daon.commerce.user.application.exception.UserNotFoundException
import com.daon.commerce.user.application.port.UserRepository
import org.springframework.stereotype.Service

@Service
class GetUserService(private val userRepository: UserRepository) {
    operator fun invoke(query: UserQuery): UserResult {
        val user = userRepository.findById(query.userId) ?: throw UserNotFoundException(query.userId)
        return UserResult.from(user)
    }
}
