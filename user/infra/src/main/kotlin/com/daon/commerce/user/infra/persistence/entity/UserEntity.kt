package com.daon.commerce.user.infra.persistence.entity

import com.daon.commerce.user.domain.Email
import com.daon.commerce.user.domain.User
import com.daon.commerce.user.domain.UserRole
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "users")
class UserEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(nullable = false, length = 255)
    var email: String,
    @Column(name = "password_hash", nullable = false, length = 60)
    var passwordHash: String,
    @Column(nullable = false, length = 50)
    var name: String,
    @Column(name = "created_at", nullable = false)
    var createdAt: Instant,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var role: UserRole = UserRole.USER,
) {
    fun toDomain(): User {
        return User(
            id = checkNotNull(id) { "user not persisted" },
            email = Email.of(email),
            passwordHash = passwordHash,
            name = name,
            createdAt = createdAt,
            role = role,
        )
    }
}
