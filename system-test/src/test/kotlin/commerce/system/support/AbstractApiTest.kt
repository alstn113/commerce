package commerce.system.support

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient

/** HTTP 응답. body는 JSON을 그대로 푼 값(Map·List·null). */
data class Res(val status: Int, val body: Any?) {
    @Suppress("UNCHECKED_CAST")
    val map get() = body as Map<String, Any?>
}

/** @param userId 넣으면 게이트웨이가 붙이는 사용자 헤더(X-User-Id)를 보냅니다. */
class Http(private val userId: Long? = null, private val baseUrl: () -> String) {
    private val rest = RestClient.create()
    private val json = jacksonObjectMapper()

    fun asUser(id: Long) = Http(id, baseUrl)

    fun get(path: String) = call(HttpMethod.GET, path, null)
    fun post(path: String, body: Any? = null) = call(HttpMethod.POST, path, body)
    fun put(path: String, body: Any?) = call(HttpMethod.PUT, path, body)
    fun delete(path: String) = call(HttpMethod.DELETE, path, null)

    private fun call(method: HttpMethod, path: String, body: Any?): Res {
        val req = rest.method(method).uri(baseUrl() + path).contentType(MediaType.APPLICATION_JSON)
        if (userId != null) req.header("X-User-Id", userId.toString())
        if (body != null) req.body(body)
        return req.exchange { _, res ->
            val text = res.body.readAllBytes().toString(Charsets.UTF_8)
            Res(res.statusCode.value(), if (text.isBlank()) null else json.readValue(text, Any::class.java))
        }!!
    }
}

/** API 하나를 진입부터 DB까지 HTTP로(heymoa: {Controller}ApiTest). 여러 API를 엮는 흐름은 인수 테스트 자리입니다. */
abstract class AbstractApiTest : AbstractIntegrationTest() {
    @Autowired lateinit var env: Environment

    /** 포트는 호출 시점에 읽습니다: local.server.port는 웹 서버가 뜬 뒤에 환경에 들어갑니다. */
    val orderApi by lazy { Http { "http://localhost:${env.getProperty("local.server.port")}" } }
    val couponApi by lazy { Http { Env.couponUrl } }
    val notificationApi by lazy { Http { "http://localhost:${Env.notificationApp.webServer.port}" } }
}
