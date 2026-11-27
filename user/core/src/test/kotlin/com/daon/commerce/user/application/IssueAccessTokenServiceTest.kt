package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.AccessTokenResult
import com.daon.commerce.user.application.dto.IssueAccessTokenCommand
import com.daon.commerce.user.application.exception.InvalidCredentialsException
import com.daon.commerce.user.application.exception.PasswordTooLongException
import com.daon.commerce.user.application.port.AccessTokenPort
import com.daon.commerce.user.application.port.PasswordHashPort
import com.daon.commerce.user.application.port.UserRepository
import com.daon.commerce.user.domain.Email
import com.daon.commerce.user.domain.User
import com.daon.commerce.user.domain.UserRole
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class IssueAccessTokenServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-27T00:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val user = User(
            id = 7,
            email = Email.of("buyer@example.com"),
            passwordHash = "hashed",
            name = "구매자",
            createdAt = now,
            role = UserRole.USER,
        )

        describe("로그인") {
            it("비밀번호가 맞으면 사용자 ID로 토큰을 발급한다") {
                val userRepository = mockk<UserRepository>()
                val passwordHashPort = mockk<PasswordHashPort>()
                val accessTokenPort = mockk<AccessTokenPort>()
                every { userRepository.findByEmail(Email.of("buyer@example.com")) } returns user
                every { passwordHashPort.matches(rawPassword = "password-1234", passwordHash = "hashed") } returns true
                val token = AccessTokenResult(
                    accessToken = "token",
                    expiresInSeconds = 900,
                )
                every {
                    accessTokenPort.issue(
                        userId = 7,
                        role = UserRole.USER,
                        issuedAt = now,
                    )
                } returns token
                val issueAccessTokenService = IssueAccessTokenService(
                    userRepository = userRepository,
                    passwordHashPort = passwordHashPort,
                    accessTokenPort = accessTokenPort,
                    clock = clock,
                )

                val command = IssueAccessTokenCommand(
                    email = "BUYER@example.com",
                    password = "password-1234",
                )

                issueAccessTokenService(command) shouldBe token
            }

            it("비밀번호가 틀리면 토큰 없이 거절한다") {
                val userRepository = mockk<UserRepository>()
                val passwordHashPort = mockk<PasswordHashPort>()
                val accessTokenPort = mockk<AccessTokenPort>()
                every { userRepository.findByEmail(any()) } returns user
                every { passwordHashPort.matches(rawPassword = any(), passwordHash = "hashed") } returns false
                val issueAccessTokenService = IssueAccessTokenService(
                    userRepository = userRepository,
                    passwordHashPort = passwordHashPort,
                    accessTokenPort = accessTokenPort,
                    clock = clock,
                )

                val command = IssueAccessTokenCommand(
                    email = "buyer@example.com",
                    password = "wrong-password",
                )

                shouldThrow<InvalidCredentialsException> { issueAccessTokenService(command) }
                verify(exactly = 0) {
                    accessTokenPort.issue(
                        userId = any(),
                        role = any(),
                        issuedAt = any(),
                    )
                }
            }

            it("없는 이메일도 같은 예외로 거절하고 비밀번호 비교를 똑같이 거친다") {
                val userRepository = mockk<UserRepository>()
                val passwordHashPort = mockk<PasswordHashPort>()
                val accessTokenPort = mockk<AccessTokenPort>()
                every { userRepository.findByEmail(any()) } returns null
                every { passwordHashPort.matches(rawPassword = "password-1234", passwordHash = null) } returns false
                val issueAccessTokenService = IssueAccessTokenService(
                    userRepository = userRepository,
                    passwordHashPort = passwordHashPort,
                    accessTokenPort = accessTokenPort,
                    clock = clock,
                )

                val command = IssueAccessTokenCommand(
                    email = "nobody@example.com",
                    password = "password-1234",
                )

                shouldThrow<InvalidCredentialsException> { issueAccessTokenService(command) }
                verify(exactly = 1) { passwordHashPort.matches(rawPassword = "password-1234", passwordHash = null) }
            }

            it("UTF-8로 72바이트를 넘는 비밀번호는 가입과 같은 예외로 거절하고 사용자를 찾지 않는다") {
                val userRepository = mockk<UserRepository>()
                val issueAccessTokenService = IssueAccessTokenService(
                    userRepository = userRepository,
                    passwordHashPort = mockk(),
                    accessTokenPort = mockk(),
                    clock = clock,
                )

                val command = IssueAccessTokenCommand(
                    email = "buyer@example.com",
                    password = "가".repeat(25),
                )

                shouldThrow<PasswordTooLongException> { issueAccessTokenService(command) }
                verify(exactly = 0) { userRepository.findByEmail(any()) }
            }
        }
    })
