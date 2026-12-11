# 서비스 간 호출과 이벤트

## HTTP 호출

클라이언트 요청은 Gateway를 거칩니다. 내부 HTTP 호출은 서비스끼리 직접 보냅니다.

| 호출하는 곳 | 받는 곳 | 용도 |
| --- | --- | --- |
| Gateway | order, coupon, notification, catalog, user, display | 공개 API 요청 전달 |
| order | coupon | 할인액 조회와 쿠폰 예약 |
| catalog, display | order | 상품 원본 조회. catalog는 초기 색인과 순위 재구축에도 order의 데이터를 사용 |
| order, coupon, notification, display | user | JWT 검증용 공개 키 조회 |
| notification | user | SES 발송 프로필에서 수신 이메일 조회 |
| order | PG사 | 결제 승인, 조회, 취소, 대사 자료 조회 |
| PG사 | Gateway → order | 결제 상태 웹훅 |
| notification | 외부 알림 서비스 | 주문 알림 발송 |

Gateway를 포함한 서비스 7개는 각각 하나의 실행 단위입니다. 스케줄러나 Kafka 컨슈머가 있는 서비스는 API와 같은 프로세스에서 실행합니다.

## Kafka 토픽

| 토픽 | 발행 | 소비 | 키 |
| --- | --- | --- | --- |
| `order-events` | order | notification, catalog 랭킹 | `orderId` |
| `coupon-usage-commands` | order | coupon | `orderId` |
| `coupon-usage-results` | coupon | order | `orderId` |
| `coupon-issue-requests` | coupon API 및 복구 워커 | coupon 발급 컨슈머 | `templateId` |
| `product-events` | order | catalog 색인 | `productId` |

[주문·결제와 쿠폰 발급 흐름](03-runtime.md) · [OpenAPI·AsyncAPI 계약](../contracts/README.md)
