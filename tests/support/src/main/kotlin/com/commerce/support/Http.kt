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
            baseUrl = baseUrl,
        )
    }

    fun withHeader(name: String, value: String): Http {
        return Http(
            accessToken = accessToken,
            headers = headers + (name to value),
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
        val request = restClient
            .method(method)
            .uri(baseUrl() + path)
            .contentType(MediaType.APPLICATION_JSON)
        if (accessToken != null) {
            request.header("Authorization", "Bearer $accessToken")
        }
        headers.forEach { (name, value) -> request.header(name, value) }
        if (body != null) {
            request.body(body)
        }
        val result = request.exchange { _, response ->
            val text = response.body.readAllBytes().toString(Charsets.UTF_8)
            val parsedBody = if (text.isBlank()) null else objectMapper.readValue(text, Any::class.java)
            HttpResult(status = response.statusCode.value(), body = parsedBody)
        }
        return checkNotNull(result) { "응답이 없음: $method $path" }
    }
}
