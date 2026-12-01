package com.commerce.support

import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class Http(
    private val accessToken: String? = null,
    private val headers: Map<String, String> = emptyMap(),
    private val contract: ApiContract? = null,
    private val baseUrl: () -> String,
) {
    private val restClient = RestClient
        .builder()
        .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(Duration.ofSeconds(10)) })
        .build()
    private val objectMapper = jacksonObjectMapper()

    fun asUser(userId: Long): Http {
        return withToken(TestJwt.token(userId))
    }

    fun asAdmin(): Http {
        return withToken(TestJwt.admin())
    }

    fun withToken(accessToken: String): Http {
        return Http(
            accessToken = accessToken,
            headers = headers,
            contract = contract,
            baseUrl = baseUrl,
        )
    }

    fun withHeader(name: String, value: String): Http {
        return Http(
            accessToken = accessToken,
            headers = headers + (name to value),
            contract = contract,
            baseUrl = baseUrl,
        )
    }

    // 왜: 계약 밖의 입력 형태(빈 값·반복 매개변수, 선언하지 않은 본문 속성)를 서버가 받아들이는지 보는 시험만 계약 확인에서 뺌
    fun withoutContract(): Http {
        return Http(
            accessToken = accessToken,
            headers = headers,
            contract = null,
            baseUrl = baseUrl,
        )
    }

    fun get(path: String): HttpResult {
        return call(method = HttpMethod.GET, path = path, body = null)
    }

    fun post(path: String, body: Any? = null): HttpResult {
        return call(method = HttpMethod.POST, path = path, body = body)
    }

    fun put(path: String, body: Any?): HttpResult {
        return call(method = HttpMethod.PUT, path = path, body = body)
    }

    fun patch(path: String, body: Any?): HttpResult {
        return call(method = HttpMethod.PATCH, path = path, body = body)
    }

    fun delete(path: String): HttpResult {
        return call(method = HttpMethod.DELETE, path = path, body = null)
    }

    private fun call(method: HttpMethod, path: String, body: Any?): HttpResult {
        val bodyText = bodyTextOf(body)
        val requestHeaders = requestHeaders()
        val request = restClient
            .method(method)
            .uri(baseUrl() + path)
            .contentType(MediaType.APPLICATION_JSON)
        requestHeaders.forEach { (name, value) -> request.header(name, value) }
        if (bodyText != null) {
            request.body(bodyText)
        }
        val result = request.exchange { _, response ->
            val text = response.body.readAllBytes().toString(Charsets.UTF_8)
            val parsedBody = if (text.isBlank()) null else objectMapper.readValue(text, Any::class.java)
            contract?.verify(
                ApiContract.Call(
                    request = ApiContract.CallRequest(method.name(), path, requestHeaders, bodyText),
                    response = ApiContract.CallResponse(
                        status = response.statusCode.value(),
                        contentType = response.headers.contentType?.toString(),
                        body = text,
                    ),
                ),
            )
            HttpResult(status = response.statusCode.value(), body = parsedBody)
        }
        return checkNotNull(result) { "응답이 없음: $method $path" }
    }

    private fun requestHeaders(): Map<String, String> {
        val authorization = if (accessToken == null) emptyMap() else mapOf("Authorization" to "Bearer $accessToken")
        return authorization + headers
    }

    private fun bodyTextOf(body: Any?): String? {
        return when (body) {
            null -> null
            is String -> body
            else -> objectMapper.writeValueAsString(body)
        }
    }
}
