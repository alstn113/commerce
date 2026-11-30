package com.commerce.user.config

import com.commerce.user.application.EnsureAdminService
import com.commerce.user.application.dto.EnsureAdminResult
import com.commerce.user.application.dto.RegisterUserCommand
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

@Component
@Profile("local")
@EnableConfigurationProperties(LocalAdminProperties::class)
class LocalAdminInitializer(
    private val ensureAdminService: EnsureAdminService,
    private val localAdminProperties: LocalAdminProperties,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(arguments: ApplicationArguments) {
        val command = RegisterUserCommand(
            email = localAdminProperties.email,
            password = localAdminProperties.password,
            name = localAdminProperties.name,
        )
        val result = ensureAdminService(command)
        when (result) {
            EnsureAdminResult.CREATED -> log.info("로컬 관리자 {}를 만들었습니다", localAdminProperties.email)

            EnsureAdminResult.ALREADY_ADMIN -> log.info("로컬 관리자 {}가 이미 있습니다", localAdminProperties.email)

            EnsureAdminResult.EXISTING_USER_NOT_PROMOTED -> log.warn(
                "{}는 일반 사용자로 이미 가입되어 있어 관리자로 올리지 않았습니다. 그 행을 지우고 다시 띄우세요",
                localAdminProperties.email,
            )
        }
    }
}
