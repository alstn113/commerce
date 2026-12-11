# 서비스별 저장소

로컬에서는 MySQL 인스턴스 하나에 서비스별 논리 DB 다섯 개를 둡니다. 각 서비스는 자기 DB에 접근하고, 다른 서비스의 원본은 API나 이벤트로 받습니다.

| 서비스 | MySQL | 그 밖에 쓰는 저장소 |
| --- | --- | --- |
| order | `order_db` — 상품, SKU 재고, 장바구니, 주문, 결제 | — |
| coupon | `coupon_db` — 쿠폰 발급과 사용 기록 | Valkey — 선착순 접수, 발행 복구용 Stream, 행사 화면의 발급 결과 |
| notification | `notification_db` — 알림과 발송 작업 | Valkey — 워커 공용 발송 한도 |
| catalog | — | OpenSearch — 상품 검색 색인. 랭킹 전용 Valkey — 인기 순위 |
| user | `user_db` — 사용자 계정 | — |
| display | `display_db` — 기획전 편성 | 전시 전용 Valkey — 기획전 카드 캐시 |
| Gateway | — | Valkey — API 요청 한도 |

로컬의 쿠폰, 알림, Gateway는 기본 Valkey를 공유합니다. 인기 순위와 기획전 캐시는 각각 전용 Valkey를 사용합니다.

[서비스별 데이터 모델과 ERD](04-data.md) · [로컬 실행](../local-development.md)
