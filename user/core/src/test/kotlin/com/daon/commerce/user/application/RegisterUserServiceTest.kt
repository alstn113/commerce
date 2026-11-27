package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.RegisterUserCommand
import com.daon.commerce.user.application.exception.PasswordTooLongException
import com.daon.commerce.user.application.port.PasswordHashPort
import com.daon.commerce.user.application.port.UserRepository
import com.daon.commerce.user.domain.Email
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RegisterUserServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-27T00:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)

        describe("가입") {
            it("비밀번호는 해시로, 이메일은 정규화해 저장하고 새 사용자 ID를 돌려준다") {
                val userRepository = mockk<UserRepository>()
                val passwordHashPort = mockk<PasswordHashPort>()
                every { passwordHashPort.hash("password-1234") } returns "hashed"
                every {
                    userRepository.insert(
                        email = Email.of("buyer@example.com"),
                        passwordHash = "hashed",
                        name = "구매자",
                        createdAt = now,
                    )
                } returns 7L
                val registerUserService = RegisterUserService(
                    userRepository = userRepository,
                    passwordHashPort = passwordHashPort,
                    clock = clock,
                )

                val command = RegisterUserCommand(
                    email = " Buyer@Example.com",
                    password = "password-1234",
                    name = " 구매자 ",
                )

                registerUserService(command) shouldBe 7L
            }

            it("UTF-8로 72바이트를 넘는 비밀번호는 해시하지 않고 거절한다") {
                val userRepository = mockk<UserRepository>()
                val passwordHashPort = mockk<PasswordHashPort>()
                val registerUserService = RegisterUserService(
                    userRepository = userRepository,
                    passwordHashPort = passwordHashPort,
                    clock = clock,
                )

                val command = RegisterUserCommand(
                    email = "buyer@example.com",
                    password = "가".repeat(25),
                    name = "구매자",
                )

                shouldThrow<PasswordTooLongException> { registerUserService(command) }
                verify(exactly = 0) { passwordHashPort.hash(any()) }
            }
        }
    })
