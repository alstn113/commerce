package com.commerce.support

import io.restassured.RestAssured.given
import io.restassured.RestAssuredClient
import io.restassured.config.DecoderConfig.decoderConfig
import io.restassured.config.HttpClientConfig.httpClientConfig
import io.restassured.config.RedirectConfig.redirectConfig
import io.restassured.config.RestAssuredConfig.config
import io.restassured.response.Response
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType.APPLICATION_JSON_VALUE
import org.springframework.web.util.DefaultUriBuilderFactory
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class Http(
    private val accessToken: String? = null,
    private val headers: Map<String, String> = emptyMap(),
    private val contract: ApiContract? = null,
    private val baseUrl: () -> String,
) {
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

    // 계약 밖의 입력 형태(빈 값·반복 매개변수, 선언하지 않은 본문 속성)를 서버가 받아들이는지 보는 시험만 계약 확인에서 뺌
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

    fun getText(path: String): HttpResult {
        val response = send(HttpMethod.GET, path, requestHeaders(), bodyText = null)
        return HttpResult(status = response.statusCode(), body = response.asString())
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
        val response = send(method, path, requestHeaders + ("Content-Type" to APPLICATION_JSON_VALUE), bodyText)
        val text = response.asByteArray().toString(Charsets.UTF_8)
        val parsedBody = if (text.isBlank()) null else objectMapper.readValue(text, Any::class.java)
        contract?.verify(
            ApiContract.Call(
                request = ApiContract.CallRequest(method.name(), path, requestHeaders, bodyText),
                response = ApiContract.CallResponse(
                    status = response.statusCode(),
                    contentType = response.header("Content-Type"),
                    body = text,
                ),
            ),
        )
        return HttpResult(status = response.statusCode(), body = parsedBody)
    }

    private fun send(
        method: HttpMethod,
        path: String,
        requestHeaders: Map<String, String>,
        bodyText: String?,
    ): Response {
        val uri = uriBuilder.expand(baseUrl() + path)
        val request = given(client).headers(requestHeaders)
        if (bodyText != null) {
            request.body(bodyText)
        }
        return request.request(method.name(), uri)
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

    private companion object {
        val uriBuilder = DefaultUriBuilderFactory()
        val client: RestAssuredClient = RestAssuredClient
            .builder()
            .urlEncodingEnabled(false)
            .config(
                config()
                    .httpClient(httpClientConfig().readTimeout(Duration.ofSeconds(10)))
                    .decoderConfig(decoderConfig().defaultContentCharset(Charsets.UTF_8))
                    .redirect(redirectConfig().followRedirects(false)),
            ).build()
    }
}
