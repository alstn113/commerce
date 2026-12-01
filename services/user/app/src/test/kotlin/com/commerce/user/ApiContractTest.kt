package com.commerce.user

import com.commerce.support.ApiContract
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ApiContractTest {
    private val contract = ApiContract.of("user")

    @Test
    fun `계약대로의 호출은 통과한다`() {
        shouldNotThrowAny {
            contract.verify(register(status = 201, body = """{"userId":1}"""))
            contract.verify(register(status = 409, body = """{"code":"EMAIL_ALREADY_USED"}"""))
        }
    }

    @Test
    fun `계약에 없는 상태는 실패한다`() {
        val failure =
            shouldThrow<AssertionError> { contract.verify(register(status = 418, body = """{"code":"TEAPOT"}""")) }

        failure.message shouldContain "API 계약 위반"
    }

    @Test
    fun `본문이 스키마와 다르면 실패한다`() {
        shouldThrow<AssertionError> { contract.verify(register(status = 201, body = """{"id":1}""")) }
        shouldThrow<AssertionError> { contract.verify(register(status = 201, body = """{"userId":1,"extra":true}""")) }
    }

    @Test
    fun `계약에 없는 응답 Content-Type은 실패한다`() {
        val plainText = ApiContract.Call(
            request = ApiContract.CallRequest("POST", "/api/v1/users", emptyMap(), VALID_REQUEST),
            response = ApiContract.CallResponse(201, "text/plain", """{"userId":1}"""),
        )

        shouldThrow<AssertionError> { contract.verify(plainText) }
    }

    @Test
    fun `계약에 없는 오류 코드는 실패한다`() {
        shouldThrow<AssertionError> { contract.verify(register(status = 409, body = """{"code":"SOMETHING_ELSE"}""")) }
    }

    @Test
    fun `계약에 없는 경로는 거절했을 때만 통과한다`() {
        shouldNotThrowAny {
            contract.verify(call(method = "GET", uri = "/api/v1/none", status = 404, body = """{"code":"NOT_FOUND"}"""))
        }
        shouldThrow<AssertionError> {
            contract.verify(
                call(method = "GET", uri = "/api/v1/none", status = 200, body = "{}"),
            )
        }
    }

    @Test
    fun `서버가 받아들인 요청이 계약과 다르면 실패하고 거절한 요청은 보지 않는다`() {
        val invalidRequest = """{"email":"not-an-email","name":"","password":"1"}"""

        shouldThrow<AssertionError> {
            contract.verify(register(status = 201, body = """{"userId":1}""", requestBody = invalidRequest))
        }
        shouldNotThrowAny {
            contract.verify(
                register(
                    status = 400,
                    body = """{"code":"BAD_REQUEST","field":"email"}""",
                    requestBody = invalidRequest,
                ),
            )
        }
    }

    private fun register(status: Int, body: String, requestBody: String = VALID_REQUEST): ApiContract.Call {
        return call(method = "POST", uri = "/api/v1/users", status = status, body = body, requestBody = requestBody)
    }

    private fun call(
        method: String,
        uri: String,
        status: Int,
        body: String,
        requestBody: String? = null,
    ): ApiContract.Call {
        return ApiContract.Call(
            request = ApiContract.CallRequest(method, uri, emptyMap(), requestBody),
            response = ApiContract.CallResponse(status, "application/json", body),
        )
    }

    companion object {
        private const val VALID_REQUEST = """{"email":"user@example.com","name":"홍길동","password":"password-1234"}"""
    }
}
