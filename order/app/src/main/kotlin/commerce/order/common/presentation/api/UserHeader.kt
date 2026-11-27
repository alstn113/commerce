package commerce.order.common.presentation.api

/** 사용자 ID는 게이트웨이가 인증한 뒤 넣는 헤더에서만 받습니다(경로·본문의 사용자 ID는 클라이언트가 바꿀 수 있음). */
const val USER_HEADER = "X-User-Id"
