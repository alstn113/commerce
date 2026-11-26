package commerce.coupon.application

/**
 * 명령의 답. 명령 기록에 그대로 저장되고 재전송에 그대로 돌려줍니다.
 * code는 계약(51 §3)의 결과 번호이고, presentation이 같은 번호의 HTTP 상태로 내보냅니다.
 */
data class Reply(val code: Int, val body: Map<String, Any?>) {
    val ok get() = code == OK

    companion object {
        const val OK = 200; const val ACCEPTED = 202; const val UNAVAILABLE = 503; const val FORBIDDEN = 403; const val BAD_REQUEST = 400; const val NOT_FOUND = 404
        const val CONFLICT = 409; const val UNPROCESSABLE = 422; const val TOO_EARLY = 425

        fun ok(vararg pairs: Pair<String, Any?>) = Reply(OK, mapOf(*pairs))
        fun error(code: Int, reason: String, vararg extra: Pair<String, Any?>) = Reply(code, mapOf("code" to reason, *extra))
    }
}
