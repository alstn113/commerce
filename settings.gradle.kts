rootProject.name = "commerce"

// 서비스마다 core(domain+application) / infra(포트 구현) / app(presentation+조립). 서비스끼리는 서로의 모듈을 의존하지 않습니다.
include(
    "order:core", "order:infra", "order:app",
    "coupon:core", "coupon:infra", "coupon:app",
    "notification:core", "notification:infra", "notification:app",
    "system-test",
)
