---
paths:
  - "**/infra/**/kafka/**"
  - "**/presentation/consumer/**"
  - "**/outbox/**"
  - "**/*EventRecorder*.kt"
  - "**/*Relay*.kt"
  - "**/*ProductEvent*.kt"
  - "**/ProductChangeHandler.kt"
  - "**/catalog/**/indexing/**"
  - "**/catalog/**/ranking/**"
  - "**/catalog/**/search/**"
  - "**/config/*Kafka*.kt"
  - "tests/support/src/main/resources/contracts/**"
---

Kafka 전달 순서에 의존하지 않습니다. 수신 쪽에서 멱등 처리하고 조건부로 종료합니다. 발행에 실패하면 저장한 기록을 재발행합니다.

# 메시징과 전송 계약

계약 원본은 [docs/contracts](../../docs/contracts/README.md)입니다(서비스마다 `asyncapi/<서비스>.yaml`에 토픽·키·보내고 받는 연산, 본문은 `schemas/`, 동기 API는 `openapi/`). 규칙은 [API·메시지 계약](contracts.md)입니다. 이 문서는 전달·복구 규칙을 다룹니다.

## 현재 전송 계약

| 흐름 | 전달과 복구 | 검사 방법 |
|---|---|---|
| 쿠폰 사용 | `reserve`는 동기 HTTP입니다. `confirm`·`release`·`restore`는 주문 상태 변경과 같은 트랜잭션에서 outbox에 기록하고, 커밋 직후 비동기로 깨운 릴레이가 `orderId`를 키로 `coupon-usage-commands`에 발행합니다. 같은 릴레이가 놓친 신호·재시도 가능 행·결과 기한을 넘긴 행을 기본 2초 간격으로 조회합니다(`commerce.coupon-commands-poll-delay`). 쿠폰은 멱등으로 처리해 `coupon-usage-results`로 결과를 돌려주고, 주문은 결과를 outbox 행에 조건부로 반영합니다. 결과가 없으면 기한 뒤 같은 `commandId`로 재발행합니다. 확정이 최종 거절(422급)되면 주문을 보류하고 승인 취소로 넘깁니다. 절차는 [쿠폰 명령의 Kafka 전환](#쿠폰-명령의-kafka-전환)입니다. | `OutboxRelaySchedulerTest`, `RelayCouponCommandsServiceIT`, `CouponCommandDeliveryIT`, `CouponReplyListenerIT`, `UsageCommandListenerIT`, `CancelHeldOrdersServiceIT` |
| 주문 사건 | 주문 상태와 직렬화한 사건을 함께 커밋합니다. 커밋 직후 같은 인스턴스의 비동기 릴레이를 깨웁니다. 롤백 때는 깨우지 않고, 각 인스턴스에서 발행 경로는 한 번에 하나만 실행하고, 실행 중에 들어온 커밋 신호는 추가 조회 한 번으로 합칩니다. 놓친 신호와 재시도는 같은 조회 경로로 처리합니다(`commerce.order-events-poll-delay`, 기본 2초). 릴레이는 한 번에 최대 50건을 임대하며, 주문별 앞 사건이 발행된 뒤 `orderId`를 키로 `order-events`에 발행하고, 새 전송은 5초 전송 기한 안에서만 시작하고(`send()`가 `max.block.ms` 3초까지 막히므로 기한이 지나면 배치 나머지는 건너뛰어 재시도로 돌립니다), ACK는 전송이 끝난 뒤 배치 전체에 하나의 5초 기한으로 기다립니다(전송 5초 + 마지막 호출 3초 + ACK 5초가 임대 30초보다 짧음). 확인된 것만 임대 안에 완료로 기록합니다(`RelayOrderEventsServiceTest`·`RelayPublishHandlerTest`). 알림은 `eventId`로 중복을 제거하고(ID 36자·종류 40자 초과는 DLT) inbox와 알림을 함께 커밋한 뒤 ack합니다. 발행 뒤 완료 기록에 실패하면 같은 사건을 재발행합니다. | `OutboxRelaySchedulerTest`, `RelayOrderEventsServiceIT`, `OrderEventListenerIT` |
| 선착순 발급 | Valkey Lua에서 자리와 Stream 요청을 함께 저장합니다. API가 `templateId`를 키로 `coupon-issue-requests`에 즉시 발행하고 Kafka ACK 뒤에만 202를 반환합니다. ACK가 확인되지 않으면 503을 반환하며, 복구 워커가 오래 남은 Stream 요청을 재발행합니다. Kafka ACK 뒤에만 Stream 항목을 지웁니다. 소비자는 같은 행사의 요청을 묶고 템플릿·사용자 조합으로 중복 발급을 막습니다. DB 커밋과 Valkey 결과 반영을 마친 뒤 ack합니다. [ADR 0003](../../docs/adr/0003-first-come-coupon-loss.md) | `EnterFirstComeServiceTest`, `FirstComeCouponIT`, `FirstComeRecoveryIT`, `FirstComeBatchIT` |
| 상품 변경 | order가 상품·SKU 변경과 `product_events` 행을 한 트랜잭션에 기록하고(실제로 바뀐 요청만 상품 `version` + 1과 사건 한 건, 대표가가 그대로여도 마찬가지이며 재고 변화는 사건이 없음), 커밋 직후 비동기로 깨운 릴레이가 `productId`를 키로 `product-events`에 발행합니다. 놓친 신호와 재시도는 같은 릴레이가 기본 5초 간격으로 조회합니다(`commerce.product-events-poll-delay`). 전송 시작과 ACK 대기는 주문 사건과 같이 각각 5초 기한 안에서만 진행하고, 확인된 것만 임대 안에 완료로 기록합니다(ACK 뒤 기록이 실패하면 같은 `eventId`로 재전송). `data`는 `name`·`category`·`price`(대표가)·`status`에 선택 필드 `optionNames`·`skus[{skuId, firstOptionValue, secondOptionValue, price, status}]`(삭제 안 된 SKU 전부, id 순, 재고 없음)를 더한 v1입니다. catalog(`catalog-indexer`)는 상품별 최신 `version`을 `external` 버전으로 색인합니다. 삭제·판매중지는 문서를 남기는 상태 사건이고 별칭 `products-visible`만 `ON_SALE`을 보입니다. 키·본문이 없거나 범위가 틀린 사건은 `product-events.DLT`로 보내고 같은 배치의 나머지는 색인합니다. 계약은 `contracts/product-events/v1/`이고 `optionNames`·`skus`가 없는 구 생산자 사건은 `v1/legacy/`로 둡니다. | `OutboxRelaySchedulerTest`, `RelayProductEventsServiceIT`, `ProductEventContractIT`, `ProductEventSizeIT`(최악 사건이 `TEXT`에 들어감), `ProductIndexingIT`(신형·늦게 온 구형 사건), catalog `ProductEventMessageTest`(구·신 fixture) |
| 인기 순위 | catalog 소비자가 `order-events`를 별도 그룹 `catalog-ranking`으로 읽어 `ORDER_PAID`는 더하고 `ORDER_PARTIALLY_CANCELED`·`ORDER_CANCELED`는 뺍니다. 랭킹 전용 Redis의 1시간 버킷 24개에 사건 ID를 중복 제거 키로 Lua 한 번에 반영합니다. 창 밖 사건은 건너뛰고 5분 넘게 미래인 `paidAt`은 `order-events.catalog-ranking.DLT`로 보냅니다. 스냅샷은 5초마다 만들고, 재구축은 1시간마다 order의 판매 집계 내부 API로 새 세대를 채워 Lua 한 번으로 교체합니다(그동안의 사건은 두 곳에 기록). 이 그룹만 첫 오프셋이 `latest`(`OrderEventListener`의 `auto.offset.reset`)입니다. `earliest`로 7일치를 다시 읽으면 재구축이 이미 센 판매를 또 더할 수 있다고 봤기 때문입니다. 그래서 커밋 오프셋이 없는 파티션(첫 배포, 파티션 증설로 생긴 새 파티션, 그룹이 비어 오프셋이 만료됨)은 그 사이 사건을 건너뛰고, 다음 정시 재구축(최대 1시간, 수동 실행 진입점은 없음)이 바로잡습니다([05](../../docs/architecture/05-deployment-aws.md) 3.1). | `RankingLuaIT`, `RankingConsumerIT`, `RankingRebuildIT`, `CatalogRankingEndToEndTest` |
| Kafka 소비 실패 | 모든 토픽에서 일시 장애는 재시도하고, 읽을 수 없는 메시지는 각 토픽의 DLT로 보냅니다. 소비 서비스가 원인을 확인하고 재처리합니다. 재처리 식별자와 호환성은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 소비자 통합 테스트, 리뷰 |

### 쿠폰 명령의 Kafka 전환

전송 보장은 순서가 아니라 쿠폰 쪽 멱등 처리·선행 상태 검사와 주문 쪽 조건부 종료에 둡니다. 토픽·그룹 이름은 주문의 `CouponReplyListener`와 쿠폰의 `UsageCommandListener`(소비자 클래스의 상수)가 정하고 `UsageTopicContractTest`가 대조합니다.

| 결정 | 내용 |
|---|---|
| reserve는 동기로 남김 | 사용자가 결제 준비에서 결과를 기다리고 실패하면 곧바로 답해야 합니다. 서킷 브레이커 `coupon`은 `reserve`에만 있습니다 |
| 토픽 | `coupon-usage-commands`(order → coupon, 그룹 `coupon-usage`), `coupon-usage-results`(coupon → order, 그룹 `order-coupon-results`). 파티션 3, 키 `orderId`. 주 토픽은 발행하는 쪽이, DLT는 소비하는 쪽이 선언합니다 |
| 순서 | 발행 순서를 믿지 않습니다. `orderId` 키는 같은 주문을 한 스레드가 처리해 잠금 경합을 줄이는 용도이고, 정확성은 수신 측 선행 상태 검사가 맡습니다. 확정 전에 `restore`가 오면 쿠폰은 상태를 바꾸지 않고 `CONFIRM_PENDING`을 돌려줍니다. 주문은 백오프 뒤 같은 명령을 재발행합니다. 소비자는 선행 명령을 기다리며 파티션을 막지 않습니다 |
| 중복·재전송 | `commandId`는 `coupon_commands` 행 id이고, 업무 중복 제거는 기존 명령 기록의 (`usageId`, 순번)과 요청 해시입니다. 같은 명령을 다시 받으면 상태를 바꾸지 않고 저장된 결과를 다시 발행하며, 같은 순번에 다른 본문이면 `IDEMPOTENCY_MISMATCH`입니다 |
| 명령 메시지 | `schemaVersion`, `commandId`, `type`(`CONFIRM`·`RELEASE`·`RESTORE`), `orderId`, `usageId`, `data`(확정 `{discountAmount}`, 해제 `{reason}`, 복원 `{cancelCompletedAt, fault}`). 순번은 `type`이 정합니다. 재발행해도 `commandId`가 같고 outbox 저장 본문의 형식은 바꾸지 않습니다 |
| 결과 메시지 | `schemaVersion`, `commandId`, `orderId`, `usageId`, `type`, `kind`, `outcome`, `compensationCouponId`·`expiresAt`(복원 보상일 때만). `kind`는 주문의 다음 행동입니다: `DONE`, `RETRY`(선행 상태 없음), 최종 거절 `BAD_REQUEST`·`NOT_FOUND`·`CONFLICT`·`UNPROCESSABLE`(HTTP 400·404·409·422와 같은 뜻). `UsageOutcome`→`kind` 표가 `httpStatusOf`와 어긋나지 않는지 모든 값으로 테스트합니다 |
| 결과 검증 | 주문은 소비 경계에서 `kind`·`type`이 알려진 값인지, `RESTORE`의 `DONE`은 `outcome`이 허용 값인지, `COMPENSATED`는 보상 쿠폰 id와 읽을 수 있는 만료 시각이 있는지 확인합니다. 어기면 행을 닫지 않고 DLT로 보내고, 행의 `command`와 결과의 `type`이 다르면 버립니다 |
| 버전 | 모든 토픽의 본문에 `schemaVersion`(정수, 지금 1)이 있고 fixture 디렉터리(`contracts/<토픽>/v1/`)와 짝을 이룹니다. 헤더가 아니라 본문이라 DLT·outbox 행·로그에 남은 메시지도 스스로 버전을 말합니다. 소비자는 지원하지 않거나 없는 값이면 재시도 없이 DLT로 보냅니다. 선택 필드 추가는 같은 버전의 호환 변경이고, 필수 필드 추가·삭제·의미 변경은 `schemaVersion`을 올린 새 버전과 소비자 전환 순서를 먼저 정합니다. 받는 쪽은 모르는 필드를 무시합니다. 토픽 이름에는 버전을 붙이지 않습니다([ADR 0007](../../docs/adr/0007-versioning.md)) |
| 위조 방지 | 메시지에는 서명을 싣지 않습니다. 쓰기·읽기 권한은 브로커 인증·인가가 맡습니다(로컬·시험 Kafka는 평문·무인증, 운영은 TLS + MSK IAM 접근 제어, [ADR 0008](../../docs/adr/0008-broker-auth-instead-of-message-signing.md)) |
| 주문 쪽 행 전이 | 릴레이는 `PENDING` → `SENDING`(임대 30초, 새 토큰) → 발행 성공하면 같은 토큰으로 임대를 결과 기한(`max(30초, 백오프)`, 백오프 1·2·4…최대 60초)으로 늘리고 시도 +1, 실패하면 `PENDING`(시도 +1, 백오프)입니다. 최종 결과(`DONE`·최종 거절)는 행이 `SENDING`·`PENDING`이면 토큰과 무관하게 조건부로 닫고 닫힌 행(`DONE`·`FAILED`)은 다시 열지 않으며, `RETRY`는 `SENDING`일 때만 `PENDING`으로 돌립니다. 행을 닫는 갱신에 성공한 트랜잭션만 후속 처리를 하고 커밋 뒤 ack합니다 |
| 후속 처리 | 해제 완료 → 시도 `CLOSED`. 복원 완료 → 주문 쿠폰 결과와 `COUPON_COMPENSATED` 사건(보상일 때). 확정 `UNPROCESSABLE` → 주문 보류 후 승인 취소. 해제 최종 거절 → 시도 `MANUAL_REVIEW`. 그 밖의 최종 거절 → 행 `FAILED`와 `ALERT` 로그 |
| 주문 상태 | 주문은 쿠폰 결과를 기다리지 않습니다. 결제 승인(`PAID`)·취소는 outbox 기록과 같은 트랜잭션에서 끝나고, 결과 사건은 `coupon_commands` 행과 후속 처리만 바꿉니다 |
| 커밋·ack 순서 | 쿠폰: DB 커밋 → 결과 발행 확인 → 명령 ack. 결과 발행이 실패하면 ack하지 않고 같은 명령을 다시 받아 저장된 결과를 재생합니다. 주문: DB 커밋 → 결과 ack. DLT 발행이 실패하면 원본 offset을 넘기지 않습니다 |
| 실패·DLT | 일시 장애는 0.5초 시작·2배·최대 30초 간격으로 횟수 상한 없이 재시도하므로 계속 실패하는 레코드는 그 파티션을 막습니다. 읽을 수 없는 메시지·알 수 없는 `type`·필수 필드 누락·결과 검증 실패는 재시도 없이 DLT로 갑니다. 쿠폰 서비스가 죽었거나 명령이 DLT로 가면 결과가 없으므로 주문 행이 기한마다 같은 명령을 재발행하고(복구되면 첫 건이 상태를 바꾸고 나머지는 저장된 결과를 재생) 시도 10번째부터 `ALERT` 로그를 남깁니다. 맞는 행이 없거나 이미 닫힌 결과는 로그만 남기고 ack하며, 재처리는 사람이 원인을 확인한 뒤 합니다 |
| 옛 HTTP 엔드포인트 | 쿠폰의 `/internal/v1/usages/*/confirm`·`release`·`restore`는 지웠습니다(배포한 적이 없어 돌아갈 옛 버전이 없음). 확정·해제·복원은 Kafka 명령으로만 받고 상태 전이 시험은 `UsageCommandListenerIT`에 있습니다. 쿠폰의 내부 HTTP는 예약, `GET /internal/v1/usages` 조회, `GET /internal/v1/coupons/discounts` 할인 계산에 사용합니다. 이미 배포한 뒤에 같은 전환을 한다면 쿠폰(소비자 추가) → 주문 순서로 먼저 올리고 옛 엔드포인트는 모든 주문 인스턴스가 바뀐 뒤 지웁니다 |
| 정리 | 종료(`DONE`·`FAILED`)한 `coupon_commands` 행은 30일 뒤 매시간 1,000건씩 지웁니다(쿠폰 명령 기록과 같은 기간). 지운 행에 늦게 온 결과는 맞는 행이 없는 결과라 로그만 남기고 ack합니다 |
| 실행 역할 | 쿠폰의 명령 소비자와 주문의 결과 소비자는 각 서비스의 `worker` 모듈에 있고 `boot`가 한 jar로 함께 띄웁니다 |

알려진 한계:

| 한계 | 지금 처리 |
|---|---|
| 쿠폰 명령 기록은 종료 30일 뒤 정리돼 그 뒤의 옛 명령은 저장된 결과를 재생하지 못합니다 | 주문이 30일 안에 결과를 반영한다고 봅니다. 쿠폰이 30일 넘게 죽어 있으면 사람이 대조합니다 |
| 확정 명령이 계속 DLT로 가면 주문은 `PAID`·쿠폰은 `RESERVED`에 남고 취소의 복원이 `CONFIRM_PENDING`을 반복하며, 영구 오류 명령은 기한마다 DLT 기록을 새로 만듭니다. 결과 토픽 발행이 영구히 실패하면 쿠폰 명령 소비 파티션도 멈춥니다(재시도 상한을 두지 않은 결정의 결과) | 10회째부터 `ALERT` 로그, 소비 지연으로 감지하고 오래된 `PENDING`·`SENDING` `coupon_commands` 행을 대조합니다. 자동 대조 작업과 재발행 상한은 없습니다 |
| 릴레이가 한 번에 20건에 같은 30초 임대를 줘서 배치 뒤쪽 행은 같은 `commandId`가 중복 발행될 수 있습니다. `commandId`는 DB 자동 증가 값이라 DB 스냅샷을 되돌리면 재사용될 수 있습니다 | 쿠폰이 멱등 처리하고, 결과는 `usageId`·`orderId`·`type`도 같아야 반영합니다 |
| 결과의 `kind`·`outcome` 모순, 메시지 키와 본문 `orderId` 불일치는 기동에서 못 잡습니다 | 생산자는 우리 코드뿐이고 정확성은 쿠폰 쪽 멱등·선행 상태 검사가 지킵니다 |
| 시험이 보지 않는 것: 주문 서버 여러 대의 결과 파티션 배정, 쿠폰 DB 지연 중 중복 처리 동시성, 구·신 바이너리 혼합 롤백 | 결과 반영은 DB 조건부 갱신이라 서버가 달라도 같고, 동시성은 쿠폰 쪽 잠금·명령 기록이 맡습니다 |

## 검색·랭킹의 장애 대응

- OpenSearch 장애(타임아웃·오류·서킷 `opensearch-search`·별칭 없음) 때만 order 내부 검색으로 DB 폴백하고 `source=DATABASE`를 표시합니다. 폴백도 불가하면 503입니다(`SearchApiIT`). 폴백 응답의 DB 커서는 서명하지 않으므로, DB 커서가 오면 검색을 한 번 시도해 정상이면 400 `INVALID_CURSOR`로 거절하고(클라이언트는 첫 페이지부터 다시), 검색 커서는 검색이 안 되면 거절합니다.
- order 재확인이 불가하면 색인 후보를 `verified=false`로 돌려주고, 되면 DB의 가격·상태가 정답이라 판매 중이 아니거나 가격 범위 밖인 후보를 뺍니다. order·OpenSearch 호출은 종류마다 타임아웃·동시 실행 상한·서킷(값은 catalog의 `application.yml`)을 두고 넘으면 보내지 않습니다.
- 전체 재색인(부트스트랩 포함)은 worker 전체에서 ShedLock(`catalog-job:reindex`, 랭킹 Redis) 임대로 한 번에 하나만 돕니다. 새 인덱스는 만들 때 별칭 `products-reindex-target`을 갖고, 모든 worker의 색인 소비자가 이 별칭이 있으면(1초 캐시, `reindex-target-cache-ttl`) 같은 문서를 같은 `version`으로 새 인덱스에도 씁니다(`require_alias`, 별칭이 없어졌으면 404 무시). 재색인은 캐시 TTL의 2배를 기다린 뒤 DB를 스캔하고(그 사이 소비자가 못 본 쓰기는 모두 스캔 전에 커밋됨) 새 인덱스 문서 수가 스캔한 수 이상인지 대조한 뒤 별칭을 한 요청으로 바꾸며 같은 요청에서 `products-reindex-target`을 뗍니다. 소비는 멈추지 않습니다([ADR 0010](../../docs/adr/0010-reindex-with-multiple-workers.md)). 거절 항목이 있거나 스캔이 실패하면 새 인덱스를 지우고 옛 인덱스를 유지합니다. 별칭이 없으면(첫 배포) 사건 소비는 재시도로 기다리고 worker가 같은 임대로 첫 색인을 합니다. 첫 색인은 이중 쓰기 전파 대기를 건너뜁니다(`ReindexClusterIT`, `ReindexProductsServiceIT`, `BootstrapReindexIT`).
- 인기 스냅샷은 worker의 5초 스케줄러만 만들고 요청은 갱신하지 않습니다. worker가 여럿이어도 ShedLock(랭킹 Redis) 임대(`snapshot-lock-min` 4초)로 주기당 한 곳만 집계하고, 임대가 겹쳐도 저장은 더 새 스냅샷만 남깁니다. 논리 만료(10초) 뒤에는 낡은 값을 주고, 만든 지 60초(`hardTtl`)가 지났거나 없으면 DB로 대신 읽지 않고 503이며, worker가 멈추면 `ranking-fresh` SLO가 알립니다. Redis가 끊기면 마지막 정상 값을 `hardTtl`까지 로컬에서 줍니다(`PopularSnapshotHotKeyIT`, `PopularSnapshotRedisOutageIT`, 임대는 `RankingSchedulerIT`).
- 랭킹 Redis가 클러스터·센티넬 접속이거나 `noeviction`이 아니면 기동을 거절합니다(`RankingRedisGuardStartupTest`). 쿠폰 Redis와 인스턴스를 나누는 것은 앱이 검사하지 않고 배포 설정이 지킵니다. 메모리가 차 쓰기가 OOM으로 실패하면 `ALERT` 로그를 남기고 소비를 멈춥니다.

알려진 한계:

- 재구축은 DB를 읽는 시점에 걸친 사건을 중복하거나 빠뜨릴 수 있어 다음 재구축에서 수렴합니다. 유실이 한 상품에 몰리면 오차 상한이 없고 주기 대사 없이 재구축이 유일한 보정입니다.
- 배포 순서: 품목·`paidAt`을 싣는 order를 먼저, 랭킹은 재구축이 끝난 뒤 공개합니다. 메시지에 서명이 없어 위조 사건은 브로커 인가가 막습니다([ADR 0008](../../docs/adr/0008-broker-auth-instead-of-message-signing.md)).
- 재색인 중에는 색인 쓰기가 두 배가 되고(검색은 옛 별칭으로 정상) 오프셋 재생이 없습니다. 기존 상품은 첫 배포 뒤 부트스트랩 재색인이 필요하고, 별칭이 있는데 어긋난 인덱스는 자동 대사하지 않습니다(주기 재색인은 `catalog.indexing.scheduled-reindex-enabled`이고 기본은 꺼짐입니다. worker마다 타이머가 있어 임대는 겹침만 막고 주기당 한 번을 보장하지 않으므로 켜려면 한 worker 설정에서만 켭니다. 재색인이 `stale-building-after`(1시간)를 넘기면 임대와 만드는 중 인덱스가 같이 낡은 것으로 풀립니다).
- 검색 가격 범위·정렬은 대표가(판매중 SKU 최저가, 품절 SKU 포함) 기준이라 색인 반영 전에는 지연이 있고, 「15,000원 이하」에 1만 원 SKU가 품절인 상품이 걸릴 수 있습니다. 구매 가능은 order가 읽을 때 계산하는 판매중 SKU 재고 합(`stock`)이며 catalog는 SKU 목록을 읽지 않습니다.
- DLT 원문 재투입은 원인 해소 뒤 원 토픽·키·본문 그대로 하고, 상품 내용 정정은 order에서 상위 `version`으로 발행합니다. 빈 DB로 ID와 `version`을 다시 시작하는 환경은 이전 Kafka 레코드와 OpenSearch 색인도 비웁니다.
- 재확인이 불가하면 색인 값 그대로(`verified=false`)라 가격순이 어긋날 수 있고, 이미 예약된 주문의 승인 시점 판매 상태는 다시 확인하지 않습니다.

## 전시 읽기의 장애 대응

display는 Kafka를 쓰지 않습니다(전시는 api·worker 분리도 없음). 노출은 쓰기 DB의 지면 머리(`exhibitions`)로, 카드(상품 이름·가격·품절)는 order 내부 API로 만든 캐시로 냅니다.

- **철회는 fail-closed입니다.** 머리를 마지막으로 성공 확인한 지 10초(`display.head.lease`)가 넘으면 낡은 200 대신 503 `EXHIBITION_UNAVAILABLE`이고, 404였던 지면도 같습니다. 머리는 로컬에서 1.5초 뒤 백그라운드로 갱신하고 2.5초에 하드 만료(동기 재읽기 300ms)입니다. 인스턴스 시계가 DB `NOW(6)`와 어긋나도 요청은 막지 않고, 오차(머리 읽기 직전·직후 시각으로 DB 왕복 지연까지 포함한 범위에서 0에 가장 가까운 값)를 `display_clock_offset_seconds` 게이지로만 냅니다. 동기화는 인프라 몫이고 알림은 이 게이지로 겁니다.
- **카드는 `version ≥ min_serve_version`이고 나이 120초 이내일 때만 나갑니다.** 일반 편집 중에는 이전 카드를 `stale: true`로 주고, 노출을 줄인 편집·재공개 직후에는 새 카드가 만들어질 때까지 503입니다. `soldOut`은 관측 60초를 넘으면 `null`입니다. 카드 버전이 머리의 `content_version`보다 크면(재공개·예약 공개 직후) 캐시를 건너뛰고 쓰기 DB 머리를 다시 읽어 그 버전을 승인받아야 나가고, 못 읽으면 503입니다. 응답을 확정하기 직전에 시각을 한 번 읽어 지면·구좌·카드 판정과 `max-age`(공개 종료·머리 유효기간·카드 제공 기한·`soldOut` 60초 경계 중 가장 가까운 것)에 같이 씁니다.
- **조립은 인스턴스당 전용 스레드 하나입니다.** 지면별 단일 비행, 대기열 32, 큐 진입 + 1.5초 기한(Redis·DB·order 청크를 시작하기 전마다 확인해 남은 시간이 없으면 새 호출을 하지 않고, 다 만든 값은 저장), 작업 중 합류한 더 높은 요구 버전은 끝난 직후 한 번 따라잡고, 실패하면 그 지면 5초·워커 전체 2초 동안 보내지 않습니다. order 호출은 100개씩 순차에 재시도가 없고 청크 하나라도 실패하면 값을 저장하지 않습니다(서킷 `order-display`).
- Redis(`allkeys-lru`, 잃어도 무해)가 멈추면 200ms 뒤 미스로 보고 직접 조립해 로컬 카드를 쓰며 복구 때 일괄 워밍은 하지 않습니다. 값은 `display:exhibition:v1:<id>`(더 큰 버전·같은 버전의 더 늦은 관측만 덮는 Lua, 거부되면 Redis의 값을 채택하고 거부된 값은 로컬에 넣지 않음)입니다. 128KB를 넘는 본문은 공개 검사가 커밋 전에 409 `EXHIBITION_NOT_PUBLISHABLE`로 거절하고, 조립 때 넘으면 조립 실패와 `ALERT` 로그입니다.
- `display_db`가 멈추면 머리 확인 10초 뒤 503이고 편집·철회·공개는 503 `EXHIBITION_STORE_UNAVAILABLE`로 성공과 구분됩니다(JDBC `socketTimeout` 3초, 철회는 호출마다 버전을 올리는 새 철회라서 503이면 상태·버전을 먼저 확인한 뒤 아직 공개 상태일 때만 재시도). 복구되면 철회된 지면은 404입니다.
- 시험은 `DisplayDatabaseOutageIT`(전용 MySQL을 일시 정지), `DisplayRedisOutageIT`, `DisplayOrderOutageIT`, `DisplayClockAndInstanceIT`, `ExhibitionRepublishIT`(서버 둘)입니다.

알려진 한계:

- order 주소는 `display.order.base-url` 하나(catalog와 같은 방식)라 운영 분배·장애 인스턴스 제외는 배포 LB 몫이고 저장소에서 검증하지 않습니다. 503 `PRODUCT_READ_BUSY`는 대수가 아니라 같은 order 인스턴스에서 display 몫(동시 2칸, `commerce.product-read.display-concurrency`)이 찼을 때 납니다. display 한 대는 order를 동시에 1건만 부르고, 부르는 쪽이 대상을 따로 고르므로 order가 모두 정상이어도 호출이 한 order 인스턴스에 몰릴 수 있습니다. 그래서 대수 계약은 최악의 몰림 기준인 `D_peak ≤ display-concurrency`(`D_peak` = 오토스케일 상한 + 롤링 추가 인스턴스)이고, 롤링에 추가 인스턴스 1대의 여유(`maximumPercent` 150%)를 주면 `D_peak` 3이라 몫을 3으로 올려야 넘지 않습니다. 넘치면 이 실패가 서킷에 세어져 30초 동안 낡은 카드(120초 한도)로 버팁니다.
- 철회 지연은 DB 정상일 때 목표 3초(계약 10초)이고 종단 캐시(`Cache-Control: max-age` 최대 3초)를 포함한 실제 시간은 배포 환경에서 확인해야 합니다.
