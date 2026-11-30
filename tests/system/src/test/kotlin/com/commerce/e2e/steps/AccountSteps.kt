package com.commerce.e2e.steps

import com.commerce.e2e.E2eEnv
import com.commerce.support.Http
import io.kotest.matchers.shouldBe
import java.sql.DriverManager

class AccountSteps(private val gateway: Http) {
    fun register(admin: Boolean = false): Account {
        val email = "e2e-${System.nanoTime()}@example.com"
        val registered = gateway.post(
            path = "/api/v1/users",
            body = mapOf("email" to email, "password" to PASSWORD, "name" to "구매자"),
        )
        registered.status shouldBe 201
        val userId = (registered.map["userId"] as Number).toLong()
        if (admin) {
            promote(userId)
        }
        val login = gateway.post(
            path = "/api/v1/auth/tokens",
            body = mapOf("email" to email, "password" to PASSWORD),
        )
        login.status shouldBe 200
        val accessToken = login.map["accessToken"] as String
        return Account(userId = userId, api = gateway.withToken(accessToken), accessToken = accessToken)
    }

    private fun promote(userId: Long) {
        DriverManager.getConnection(E2eEnv.url("user_db"), "root", "root").use { connection ->
            connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                statement.setLong(1, userId)
                statement.executeUpdate()
            }
        }
    }

    companion object {
        private const val PASSWORD = "password-1234"
    }
}
