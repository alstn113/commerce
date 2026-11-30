package com.commerce.user.application

import com.commerce.user.application.dto.EnsureAdminResult
import com.commerce.user.application.dto.RegisterUserCommand
import com.commerce.user.application.exception.EmailAlreadyUsedException
import com.commerce.user.domain.Email
import com.commerce.user.domain.User
import com.commerce.user.domain.UserRole
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class EnsureAdminServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-30T00:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val email = Email.of("admin@commerce.local")
        val command = RegisterUserCommand(
            email = " Admin@Commerce.local",
            password = "local-admin-1234",
            name = " 로컬 관리자 ",
        )
        val userRepository = mockk<UserRepository>()
        val passwordHasher = mockk<PasswordHasher>()
        val ensureAdminService = EnsureAdminService(
            userRepository = userRepository,
            passwordHasher = passwordHasher,
            clock = clock,
        )

        fun userWith(role: UserRole): User {
            return User(
                id = 1,
                email = email,
                passwordHash = "hashed",
                name = "로컬 관리자",
                role = role,
                createdAt = now,
            )
        }

        fun insertAdmin(): Long {
            return userRepository.insert(
                email = email,
                passwordHash = "hashed",
                name = "로컬 관리자",
                createdAt = now,
                role = UserRole.ADMIN,
            )
        }

        beforeEach {
            clearMocks(userRepository, passwordHasher)
            every { passwordHasher.hash("local-admin-1234") } returns "hashed"
        }

        describe("관리자 보장") {
            it("이메일이 없으면 비밀번호를 해시해 ADMIN으로 만든다") {
                every { userRepository.findByEmail(email) } returns null
                every { insertAdmin() } returns 1L

                ensureAdminService(command) shouldBe EnsureAdminResult.CREATED

                verify(exactly = 1) { insertAdmin() }
            }

            it("이미 ADMIN이면 아무것도 쓰지 않는다") {
                every { userRepository.findByEmail(email) } returns userWith(UserRole.ADMIN)

                ensureAdminService(command) shouldBe EnsureAdminResult.ALREADY_ADMIN

                verify(exactly = 0) { userRepository.insert(any(), any(), any(), any(), any()) }
            }

            it("일반 사용자로 가입된 이메일은 관리자로 올리지 않고 건너뛴다") {
                every { userRepository.findByEmail(email) } returns userWith(UserRole.USER)

                ensureAdminService(command) shouldBe EnsureAdminResult.EXISTING_USER_NOT_PROMOTED

                verify(exactly = 0) { userRepository.insert(any(), any(), any(), any(), any()) }
            }

            it("동시에 뜬 다른 서버가 먼저 만들었으면 다시 읽어 ADMIN으로 본다") {
                every { userRepository.findByEmail(email) } returnsMany listOf(null, userWith(UserRole.ADMIN))
                every { insertAdmin() } throws EmailAlreadyUsedException()

                ensureAdminService(command) shouldBe EnsureAdminResult.ALREADY_ADMIN
            }
        }
    })
