package commerce.user.application

import commerce.user.application.dto.UserQuery
import commerce.user.application.dto.UserResult
import commerce.user.application.exception.UserNotFoundException
import commerce.user.application.port.UserRepository
import org.springframework.stereotype.Service

@Service
class GetUserService(private val userRepository: UserRepository) {
    operator fun invoke(query: UserQuery): UserResult {
        val user = userRepository.findById(query.userId) ?: throw UserNotFoundException(query.userId)
        return UserResult.from(user)
    }
}
