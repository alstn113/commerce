# 서비스별 데이터 모델과 ERD

| 서비스 | 데이터 모델과 ERD |
| --- | --- |
| order | [상품과 SKU, 장바구니, 주문서, 주문, 결제](data-model/order.md) |
| coupon | [쿠폰 정책, 선착순 발급 결과, 보유 쿠폰과 사용 기록](data-model/coupon.md) |
| notification | [이벤트 수신 기록과 발송 작업](data-model/notification.md) |
| user | [사용자 계정](data-model/user.md) |
| display | [기획전과 편성 상품](data-model/display.md) |
| catalog, Gateway | [상품 검색, 인기 순위, 요청 한도](data-model/read-models.md) |

각 ERD는 핵심 관계와 제약을 보여줍니다. 전체 컬럼·인덱스·제약은 서비스별 문서에서 연결한 Flyway 마이그레이션에 있습니다.

## 서비스 간 참조

서비스 간 ID는 API나 이벤트로 전달합니다. ERD의 관계선은 코드에서 연결하는 값이며, 현재 MySQL 스키마에는 물리적 외래 키를 선언하지 않습니다.

- **사용자 ID**는 주문·보유 쿠폰·알림에 들어갑니다. 알림 서비스는 주문 이벤트에서 사용자 ID를 받습니다.
- **쿠폰 ID와 결제 시도 ID**로 주문 서비스의 결제 시도와 쿠폰 서비스의 사용 기록을 연결합니다.
- **주문 이벤트 ID**로 알림 서비스에서 같은 이벤트의 중복 반영을 막습니다.
- **상품 ID**는 기획전 편성, OpenSearch 문서, 인기 순위의 상품 키에 쓰입니다.

[서비스별 저장소](local-infrastructure.md) · [서비스 간 호출과 이벤트](02-containers.md)
