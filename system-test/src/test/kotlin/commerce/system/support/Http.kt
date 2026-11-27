package commerce.system.support

import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import tools.jackson.module.kotlin.jacksonObjectMapper

class Http(
    private val userId: Long? = null,
    private val baseUrl: () -> String,
) {
    private val restClient = RestClient.create()
    private val objectMapper = jacksonObjectMapper()

    fun asUser(id: Long): Http {
        return Http(userId = id, baseUrl = baseUrl)
    }

    fun get(path: String): HttpResult {
        return call(method = HttpMethod.GET, path = path, body = null)
    }

    fun post(
        path: String,
        body: Any? = null,
    ): HttpResult {
        return call(method = HttpMethod.POST, path = path, body = body)
    }

    fun put(
        path: String,
        body: Any?,
    ): HttpResult {
        return call(method = HttpMethod.PUT, path = path, body = body)
    }

    fun delete(path: String): HttpResult {
        return call(method = HttpMethod.DELETE, path = path, body = null)
    }

    private fun call(
        method: HttpMethod,
        path: String,
        body: Any?,
    ): HttpResult {
        val request = restClient
            .method(method)
            .uri(baseUrl() + path)
            .contentType(MediaType.APPLICATION_JSON)
        if (userId != null) {
            request.header("X-User-Id", userId.toString())
        }
        if (body != null) {
            request.body(body)
        }
        return request.exchange { _, response ->
            val text = response.body.readAllBytes().toString(Charsets.UTF_8)
            val parsedBody = if (text.isBlank()) null else objectMapper.readValue(text, Any::class.java)
            HttpResult(status = response.statusCode.value(), body = parsedBody)
        }!!
    }
}
