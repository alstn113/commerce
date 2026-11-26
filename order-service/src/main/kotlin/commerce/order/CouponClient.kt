package commerce.order

import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.ResourceAccessException
import java.time.Duration

data class CouponResponse(val status: Int, val body: Map<String, Any?>) {
    val ok get() = status == 200
}

/** 응답을 못 받음. 쿠폰 서비스가 처리했는지 모릅니다. */
class CouponUnavailableException(cause: Throwable? = null) : RuntimeException("coupon service unavailable", cause)

/** 쿠폰 서비스 내부 API(51 §3). 경로와 본문만 알고, 결과 해석은 부르는 쪽이 합니다. */
interface CouponClient {
    fun post(path: String, body: Map<String, Any?>): CouponResponse
    fun get(path: String): CouponResponse
}

fun CouponClient.reserve(userCouponId: Long, orderId: Long, attemptId: String, userId: Long, finalOrderAmount: Long) =
    post(
        "/internal/coupons/$userCouponId/reserve",
        mapOf("orderId" to orderId, "paymentAttemptId" to attemptId, "userId" to userId, "finalOrderAmount" to finalOrderAmount),
    )

class HttpCouponClient(baseUrl: String) : CouponClient {
    private val rest = RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(Duration.ofSeconds(1))
            setReadTimeout(Duration.ofSeconds(3))
        })
        .build()

    override fun post(path: String, body: Map<String, Any?>) = call { rest.post().uri(path).body(body) }
    override fun get(path: String) = call { rest.get().uri(path) }

    @Suppress("UNCHECKED_CAST")
    private fun call(req: () -> RestClient.RequestHeadersSpec<*>): CouponResponse = try {
        req().exchange { _, res ->
            val map = runCatching { res.bodyTo(Map::class.java) as Map<String, Any?>? }.getOrNull() ?: emptyMap()
            CouponResponse(res.statusCode.value(), map)
        }!!
    } catch (e: ResourceAccessException) {
        throw CouponUnavailableException(e)
    }
}
