package com.commerce.user.application

import com.commerce.user.application.dto.UserQuery
import com.commerce.user.application.dto.UserResult
import com.commerce.user.application.exception.UserNotFoundException
import org.springframework.stereotype.Service

@Service
class GetUserService(private val userRepository: UserRepository) {
    operator fun invoke(query: UserQuery): UserResult {
        val user = userRepository.findById(query.userId) ?: throw UserNotFoundException(query.userId)
        return UserResult.from(user)
    }
}
