# 데이터 모델과 서비스별 ERD

[아키텍처 안내](README.md) · [주문과 결제 흐름](03-runtime.md) · [로컬 인프라](local-infrastructure.md)

상품을 고르면 order가 SKU를 읽고, 결제하기를 누르면 판매 가능 재고를 줄인 뒤 주문을 저장합니다. 쿠폰의 예약과 사용, 알림의 수신과 발송은 각 서비스가 자기 DB에서 관리합니다. 처음이라면 아래에서 **상품과 재고 → 주문서와 주문 → 결제와 복구** 순으로 읽어 보세요.

## 서비스별 ERD

| 서비스 | MySQL 테이블 | 읽을 문서 |
| --- | ---: | --- |
| order | 19 | [상품·SKU, 장바구니·주문서, 주문·결제·취소, 복구와 메시지](data-model/order.md) |
| coupon | 7 | [쿠폰 정의, 선착순 접수, 보유 쿠폰과 사용 기록](data-model/coupon.md) |
| notification | 3 | [이벤트 수신 기록과 발송 작업](data-model/notification.md) |
| user | 1 | [사용자 계정](data-model/user.md) |
| display | 3 | [기획전, 구좌, 편성 상품](data-model/display.md) |
| catalog, gateway | 0 | [OpenSearch 색인, Valkey 랭킹과 요청 제한](data-model/read-models.md) |

총 33개에는 order, coupon, notification이 각각 갖는 `shedlock` 3개가 포함됩니다. 상세 그림은 관계를 읽는 데 필요한 열을 싣고, 컬럼 타입·기본값과 제약 전체는 서비스별 문서에 연결한 Flyway 마이그레이션에서 확인할 수 있습니다.

**PK**는 기본 키, **UK**는 유일 키입니다. 복합 키는 괄호로 묶어 적습니다. 그림의 관계선은 애플리케이션이 사용하는 **논리적 참조**입니다. 현재 다섯 MySQL 스키마에는 물리적 외래 키가 없습니다. 주문서가 정리된 뒤에도 주문이 남는 것처럼, 참조 ID가 계속 남아 원래 행보다 오래 존재할 수 있습니다. [트랜잭션과 영속성 규칙](../../.claude/rules/architecture.md#트랜잭션과-영속성)

## 서비스 사이의 참조

| 어느 값이 이어지나 | 어떻게 전달되나 |
| --- | --- |
| `users.id` → 주문·쿠폰의 `user_id` | 클라이언트 요청은 JWT의 `sub`를 사용합니다. 알림에 저장되는 `user_id`는 주문 이벤트에서 받습니다. |
| `users.email` → 알림 서비스의 SES 발송 주소 | SES 발송 어댑터는 이벤트의 `user_id`로 사용자 서비스의 내부 API를 호출합니다. |
| `user_coupons.id` ↔ 주문서·결제 시도의 `user_coupon_id` | 주문서에는 선택한 쿠폰 ID가 남습니다. 쿠폰 예약은 결제 시도 ID를 보내는 별도 HTTP 호출입니다. 확정·해제·복원 명령과 결과는 각각 Kafka 토픽으로 오갑니다. |
| `order_outbox_events.event_id` → `inbox.event_id`, `notifications.event_id` | notification이 `order-events`를 받아 같은 이벤트를 중복 반영하지 않도록 기록합니다. |
| `products.id` → `exhibition_section_products.product_id` | display는 상품 ID를 편성 정보에 보관하고, 카드를 만들 때 order에 상품 정보를 HTTP로 조회합니다. |
| `products.id` → 검색 문서 ID와 랭킹의 상품 키 | catalog는 상품 이벤트로 색인하고 주문 이벤트로 순위를 집계합니다. 전체 재색인과 순위 재구축에는 order의 내부 API를 사용합니다. |

[서비스 간 HTTP와 Kafka 토픽](02-containers.md) · [이벤트 계약](../contracts/README.md)

## 용어

- **재고와 주문 수량.** `skus.available_quantity`는 주문에 확보한 수량을 뺀 값입니다. 실제 주문은 상품과 SKU의 판매 상태도 확인합니다. 주문 품목(`order_items`)은 구매한 SKU별 묶음이고, 주문 수량 행(`order_item_units`)은 부분 취소와 환불액 계산에 사용하는 낱개 단위입니다.
- **주문서와 주문.** 주문서(`checkouts`)는 고객이 확인한 상품·가격·수량을 잠시 보관합니다. 주문(`orders`)이 생성될 때 SKU 재고를 확보합니다.
- **결제 시도와 승인.** 주문 한 건에서 결제를 여러 번 시도할 수 있습니다. 승인 여부는 주문 및 결제 시도의 상태로 판단합니다. `orders.amount_after_discount`는 주문 생성 시점부터 결제 예정액을 담으므로 금액만으로 승인 성공을 판단할 수 없습니다.
- **쿠폰 정의와 보유 쿠폰.** `coupon_templates`는 할인 조건과 발급 규칙을 정의합니다. `user_coupons`는 고객에게 발급된 한 장, `coupon_usages`는 특정 결제 시도에서의 사용 상태를 담습니다.
- **수신 기록과 발송 작업.** `inbox`는 Kafka 이벤트 수신을, `notifications`는 고객에게 보여줄 알림과 외부 발송의 진행 상태를 담습니다.
- **읽기 모델.** catalog 검색 문서와 인기 순위는 조회용으로 만든 데이터입니다. 원본의 소유자와 재구축 경로는 [읽기 모델과 보조 저장소](data-model/read-models.md)에서 확인할 수 있습니다.

## DB 제약과 애플리케이션 판단

- **DB는 언제나 성립해야 하는 조건을 지킵니다.** SKU 판매 가능 수량이 음수가 되는 갱신을 거절합니다. 주문의 할인 후 금액과 환불 상한을 검사하고, 취소 멱등키는 주문별로 정확히 일치할 때 같은 키로 판단합니다. 알림의 이벤트 ID당 발송 행은 하나입니다. 이미 있는 발송 행의 상태는 재전달로 바뀌지 않습니다.
- **애플리케이션은 업무 상태와 수명을 판단합니다.** 관리자가 입력하는 수량은 1,000만 개까지 허용하고, 주문 만료·취소로 돌려주는 수량은 별도 경로에서 더합니다. 주문 종료와 재고 반환은 같은 트랜잭션입니다. 알림 서비스는 발생한 지 90일이 지난 이벤트의 소비를 완료하고 발송 행을 만들지 않습니다.
- **읽기와 쓰기의 비용은 실제 쿼리로 확인합니다.** 주문 수량 행은 부분 취소에 쓰이므로 유지하고, 주문을 만들 때는 한 문장으로 묶어 저장합니다. 알림 임대 회수에는 상태와 임대 만료 시각 인덱스를 사용 후보로 둡니다. 메시지 보존, 배치 선점, 외부 호출의 트랜잭션 경계는 해당 서비스 문서에서 확인할 수 있습니다.

## 이름 변경과 적용

같은 수량이라도 창고의 보유 수량과 주문에 배정할 수 있는 수량을 구분합니다. 결제 금액은 할인 후 금액, 승인 상태, 취소로 반환한 금액을 따로 읽습니다. 이벤트 수신 기록과 발송 업체의 접수 결과도 각각의 단계가 드러나도록 이름을 붙입니다. [Shopify 재고 상태](https://shopify.dev/docs/apps/build/inventory-management-apps) · [토스페이먼츠 결제 요청과 승인](https://docs.tosspayments.com/guides/v2/get-started/payment-flow) · [우아한형제들 결제 장애와 대사](https://techblog.woowahan.com/15236/) · [Azure 멱등 소비자 패턴](https://learn.microsoft.com/ga-ie/azure/architecture/patterns/idempotent-consumer)

DB와 Kotlin에서는 같은 용어를 쓰고 표기만 바꿉니다. 예를 들어 판매 가능 수량은 `available_quantity`와 `availableQuantity`입니다. HTTP 응답의 `stock`, `paidAmount`, `itemCount`는 각각 판매 가능 수량, 할인 후 금액, 품목 줄 수를 담습니다. 알림의 DB 상태 `ACCEPTED`는 기존 HTTP 응답에서 `SENT`로 내려갑니다.

주문·상품 이벤트 테이블은 Kafka 발행용 아웃박스입니다. `notifications`는 고객의 알림 목록과 외부 업체의 접수 상태를 같은 행에 보관합니다. 각 테이블의 보관 대상과 정리 기준은 서비스별 데이터 모델에서 확인할 수 있습니다.

각 서비스의 `V1__init.sql`에 현재 테이블, 인덱스, 검사 제약을 모두 정의합니다. 이 기준은 새 DB에 적용합니다. 이전 V1을 실행한 DB에는 과거 체크섬과 버전 이력이 있으므로 이번 스키마로 바로 기동할 수 없습니다. 보존할 데이터가 없는 로컬 실습 환경을 새로 시작하는 방법은 [로컬 실행 안내](../local-development.md)에서 확인할 수 있습니다.
