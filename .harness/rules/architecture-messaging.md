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
  - "system-test/src/test/resources/contracts/**"
---

Kafka 전달의 정확성은 순서가 아니라 수신 쪽의 멱등 처리와 조건부 종료에 두고, 발행 실패는 저장한 기록을 다시 발행해 복구합니다.

# 메시징과 전송 계약

## 현재 전송 계약

| 흐름 | 전달과 복구 | 검사 방법 |
|---|---|---|
| 쿠폰 사용 | `reserve`는 동기 HTTP입니다. `confirm`·`release`·`restore`는 주문 상태 변경과 같은 트랜잭션에서 outbox에 기록하고, 릴레이가 `orderId`를 키로 `coupon-usage-commands`에 서명해 발행합니다. 쿠폰은 같은 명령을 멱등으로 처리하고 `coupon-usage-results`로 결과를 돌려주며, 주문은 결과를 outbox 행에 조건부로 반영합니다. 결과가 오지 않으면 기한이 지나 같은 `commandId`로 재발행하고, 확정 전에 온 `restore`는 쿠폰이 `RETRY`를 돌려줘 주문이 백오프 뒤 다시 보냅니다. 확정이 최종 거절(422급)되면 주문을 보류하고 승인 취소 흐름으로 넘깁니다. 절차는 [쿠폰 명령의 Kafka 전환](#쿠폰-명령의-kafka-전환)입니다. | `RelayCouponCommandsServiceIT`, `CouponCommandDeliveryIT`, `CouponReplyListenerIT`, `UsageCommandListenerIT`, `CancelHeldOrdersServiceIT` |
| 주문 사건 | 주문 상태와 직렬화한 사건을 함께 커밋합니다. 릴레이는 주문별 앞 사건이 발행되기를 기다리고, `orderId`를 키로 `order-events`에 발행합니다. 알림은 `eventId`로 중복을 제거하고(36자를 넘는 ID와 40자를 넘는 사건 종류는 잘려 저장되지 않게 소비 경계에서 거절해 DLT로 보냅니다) inbox와 알림을 함께 커밋한 뒤 ack합니다. 발행 성공 후 완료 기록에 실패하면 원래 사건을 재전송합니다. | `RelayOrderEventsServiceIT`, `OrderEventListenerIT` |
| 선착순 발급 | 202는 DB 접수 완료를 뜻합니다. 접수 뒤 `templateId`를 키로 `coupon-issue-requests`에 발행을 시도합니다. 발행에 실패하거나 발급 결과가 없으면 배치가 접수 행을 다시 발행합니다. Redis 당첨 뒤 DB 기록에 실패하면 같은 사용자의 재요청이 접수를 이어받습니다. 소비자는 템플릿·사용자 조합으로 중복 발급을 막고 처리 커밋 뒤 ack합니다. | `EnterFirstComeServiceTest`, `FirstComeCouponIT` |
| 상품 변경 | order가 상품 변경과 `product_events` 행을 한 트랜잭션에 기록하고릴레이가 `productId`를 키로 `product-events`에 서명해 발행합니다. catalog(`catalog-indexer`)는 서명을 항상 검증하고(끄는 설정 없음) 상품별 최신 `version`을 `external` 버전으로 색인합니다. 삭제·판매중지는 문서를 남기는 상태 사건이고 별칭 `products-visible`만 `ON_SALE`을 보입니다. 서명·범위가 틀린 사건은 `product-events.DLT`로 보내고 같은 배치의 나머지는 색인합니다. 계약은 `contracts/product-events/v1/`입니다. | `RelayProductEventsServiceIT`, `ProductEventContractIT`, `ProductIndexingIT` |
| 인기 순위 | catalog 랭킹 소비자는 `order-events`를 알림과 별도 그룹 `catalog-ranking`으로 읽어 `ORDER_PAID`는 더하고 `ORDER_PARTIALLY_CANCELED`·`ORDER_CANCELED`는 뺍니다(`data.items`·`paidAt`이 없으면 건너뜀). 랭킹 전용 Redis의 1시간 버킷 24개에 사건 ID를 중복 제거 키로 하는 Lua 한 번으로 반영하고 부호 있는 증감을 그대로 둡니다. 창 밖 사건은 건너뛰고 5분 넘게 미래인 `paidAt`은 `order-events.catalog-ranking.DLT`로 보냅니다. 스냅샷은 5초마다 만들고, 재구축은 1시간마다 order의 판매 집계 내부 API로 새 세대를 채워 Lua 한 번으로 교체하며 그동안의 사건은 두 곳에 기록합니다. | `RankingLuaIT`, `RankingConsumerIT`, `RankingRebuildIT`, `CatalogRankingEndToEndTest` |
| Kafka 소비 실패 | 모든 토픽(`order-events`, `coupon-issue-requests`, `coupon-usage-commands`, `coupon-usage-results`, `product-events`)에서 일시 장애는 재시도하고, 읽을 수 없는 메시지는 각 토픽의 DLT로 보냅니다. 소비 서비스가 원인을 확인하고 재처리합니다. 재처리 식별자와 호환성은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 소비자 통합 테스트, 리뷰 |

### 쿠폰 명령의 Kafka 전환

전송 보장은 순서가 아니라 쿠폰 쪽 멱등 처리·선행 상태 검사와 주문 쪽 조건부 종료에 둡니다. 구현은 order의 `KafkaCouponCommandPublisher`·`RelayCouponCommandsService`·`ReceiveCouponReplyService`·`CouponReplyListener`, coupon의 `UsageCommandListener`·`KafkaUsageResultPublisher`이고 토픽·그룹 이름은 `UsageKafkaConfig`와 `UsageTopicContractTest`가 대조합니다.

| 결정 | 내용 |
|---|---|
| 왜 reserve는 남기나 | 사용자가 결제 준비에서 결과를 기다리고, 실패하면 곧바로 사용자에게 답해야 합니다. 서킷 브레이커 `coupon`은 `reserve`에만 남고, 릴레이는 쿠폰이 아니라 Kafka 발행을 부릅니다(발행 타임아웃 3초, 실패는 outbox 재시도) |
| 토픽 | `coupon-usage-commands`(order 발행 → coupon 소비, 그룹 `coupon-usage`), `coupon-usage-results`(coupon 발행 → order 소비, 그룹 `order-coupon-results`). 둘 다 파티션 3, 키는 `orderId`, 주 토픽은 발행하는 쪽이, DLT는 소비하는 쪽이 선언합니다(coupon은 시작 순서 때문에 명령 토픽도 같은 설정으로 선언합니다) |
| 순서 | 발행 순서를 믿지 않습니다. 릴레이는 앞 명령을 기다리지 않고 재시도로도 순서가 뒤집히므로 키(`orderId`)는 같은 주문을 한 소비 스레드가 차례로 처리해 잠금 경합을 줄이는 용도입니다. 정확성은 수신 측 선행 상태 검사가 맡습니다. 확정 전에 `restore`가 오면(`RESERVED`) 쿠폰은 상태를 바꾸지 않고 `CONFIRM_PENDING`을 결과로 돌려주고, 주문이 백오프 뒤 같은 명령을 다시 보냅니다. 소비자는 선행 명령을 기다리며 파티션을 막지 않습니다 |
| 중복·재전송 | 명령 ID는 outbox 행 id(`commandId`)이고 업무 중복 제거는 기존 쿠폰 명령 기록의 (`usageId`, 순번)와 요청 해시입니다. 같은 명령을 다시 받으면 쿠폰은 상태를 바꾸지 않고 저장된 결과를 다시 발행합니다. 같은 순번에 다른 본문이면 `IDEMPOTENCY_MISMATCH`입니다. 소비 커밋 직후 ack 전에 죽어 다시 받아도 같습니다. HTTP 컨트롤러가 호출 바깥에서 하던 중복 키 재시도(`retryOnDuplicateKey`)는 소비자에서는 예외를 던져 컨테이너 재시도가 대신합니다 |
| 명령 메시지 `coupon-usage-commands` | `commandId`, `type`(`CONFIRM`·`RELEASE`·`RESTORE`), `orderId`, `usageId`, `data`(확정 `{discountAmount}`, 해제 `{reason}`, 복원 `{cancelCompletedAt, fault}`). 순번은 `type`이 정합니다. 발행은 outbox에 저장한 값 그대로라 재발행해도 `commandId`가 같고, 저장된 outbox 본문(`payload`, `seq` 포함)의 형식은 바꾸지 않습니다 |
| 결과 메시지 `coupon-usage-results` | `commandId`, `orderId`, `usageId`, `type`, `kind`, `outcome`, `compensationCouponId`·`expiresAt`(복원 보상일 때만). `kind`는 주문이 다음 행동을 고르는 분류입니다: `DONE`(처리됨), `RETRY`(선행 상태가 아직 없음), `BAD_REQUEST`·`NOT_FOUND`·`CONFLICT`·`UNPROCESSABLE`(최종 거절, 지금 HTTP 400·404·409·422와 같은 뜻). `outcome`은 쿠폰의 `UsageOutcome` 이름이고 주문은 `RESTORE`의 `DONE`에서 복원 결과(`RESTORED`·`NOT_RESTORED`·`COMPENSATED`)로 씁니다. 쿠폰이 `UsageOutcome`을 `kind`로 분류하는 표가 `httpStatusOf`와 어긋나지 않는지 모든 `UsageOutcome`에 대해 테스트합니다 |
| 결과 검증 | 주문은 결과를 행에 반영하기 전에 소비 경계에서 검증합니다: `kind`·`type`이 알려진 값이고, `RESTORE`의 `DONE`은 `outcome`이 `RESTORED`·`NOT_RESTORED`·`COMPENSATED`·`RELEASED`(확정이 거절된 사용 건의 복원은 해제로 끝남) 중 하나이며, `COMPENSATED`는 보상 쿠폰 id와 읽을 수 있는 만료 시각이 있어야 합니다. 어기면 행을 닫지 않고 DLT로 보내고, 행의 `command`와 결과의 `type`이 다르면 결과를 버립니다 |
| 버전 | 기존 `order-events`처럼 JSON에 버전 필드를 두지 않고 fixture 디렉터리로 고정합니다(`contracts/coupon-usage-commands/v1/`, `contracts/coupon-usage-results/v1/`). 선택 필드 추가는 호환 변경이고 필수 필드 추가·삭제·의미 변경은 새 버전과 소비자 전환 순서를 먼저 정합니다. 받는 쪽은 모르는 필드를 무시합니다 |
| 서명 | 발행하는 쪽이 `토픽\n키\n본문`의 HMAC-SHA256(키는 서비스 토큰 `commerce.internal-service-token`)을 헤더 `x-internal-signature`에 16진수로 싣고, 받는 쪽이 같은 값을 다시 구해 `MessageDigest.isEqual`로 비교합니다(명령은 order가 서명하고 coupon이 검증, 결과는 반대, `product-events`는 order가 서명하고 catalog가 검증). 헤더가 없거나 틀리면 재시도 없이 DLT로 보내고 업무 상태를 바꾸지 않습니다. 토큰이 비면 기동에 실패합니다. 토픽 ACL은 이와 별개로 두는 것이 좋지만 이 보호의 전제가 아닙니다 |
| 주문 쪽 행 전이 | 릴레이: `PENDING` → 집어서 `SENDING`(임대 30초, 새 토큰) → 발행 성공하면 같은 토큰으로 임대 기한을 「결과 기한」(`max(30초, 백오프)`, 백오프 1·2·4…최대 60초)으로 늘리고 시도 +1, 발행 실패는 같은 토큰으로 `PENDING`(시도 +1, 백오프)입니다. 릴레이의 갱신은 `SENDING`이고 자기 토큰일 때만 먹힙니다. 최종 결과(`DONE`·최종 거절)는 행이 `SENDING` 또는 `PENDING`이면 토큰과 무관하게 조건부 갱신으로 닫고(릴레이가 타임아웃으로 `PENDING`으로 돌린 뒤 온 결과도 반영) 닫힌 행(`DONE`·`FAILED`)은 다시 열지 않습니다. `RETRY`는 `SENDING`일 때만 `PENDING`(백오프)으로 돌립니다(늦게 온 옛 `RETRY`는 최종 결과를 막지 못함). 행을 닫는 갱신에 성공한 한 트랜잭션만 후속 처리를 하고 커밋 뒤 ack합니다 |
| 후속 처리 | HTTP 때와 같습니다: 해제 완료 → 시도 `CLOSED`, 복원 완료 → 주문 쿠폰 결과와 `COUPON_COMPENSATED` 사건(보상일 때), 확정이 `UNPROCESSABLE`이면 주문을 보류하고 승인 취소 흐름으로, 해제 최종 거절은 시도를 `MANUAL_REVIEW`로, 그 밖의 최종 거절은 행을 `FAILED`로 닫고 `ALERT` 로그 |
| 주문 상태 | 주문은 쿠폰 결과를 기다리지 않습니다. 결제 승인(`PAID`)·취소는 지금처럼 outbox 기록과 같은 트랜잭션에서 끝나고, 결과 사건은 outbox 행과 위 후속 처리만 바꿉니다 |
| 커밋·ack 순서 | 쿠폰: 쿠폰 DB 커밋 → 결과 발행 확인 → 명령 ack. 결과 발행이 실패하면 ack하지 않고 같은 명령을 다시 받아 저장된 결과를 재생합니다. 주문: 주문 DB 커밋 → 결과 ack. DLT 발행이 실패하면 원본 offset을 넘기지 않습니다(Spring Kafka `DefaultErrorHandler` 기본) |
| 쿠폰 서비스 다운 | 명령은 토픽에 쌓이고(보존 기간 안), 주문은 기한마다 같은 명령을 다시 발행하므로 중복이 행마다 최대 60초에 한 건씩 쌓입니다. 복구하면 첫 건이 상태를 바꾸고 나머지는 저장된 결과를 재생합니다 |
| 실패·DLT | 쿠폰·주문 소비자 모두 일시 장애는 0.5초 시작·2배·최대 30초 간격으로 재시도하되 횟수·시간 상한이 없어(기존 토픽과 같은 관례) 계속 실패하는 레코드는 그 파티션을 막고, 읽을 수 없는 메시지·알 수 없는 `type`·필수 필드 누락·서명 오류·결과 검증 실패는 재시도 없이 DLT로 갑니다. 명령이 DLT로 가면 결과가 없어 주문 행은 기한마다 재발행하고 시도 10번째부터 `ALERT` 로그를 남깁니다. 맞는 행이 없거나 이미 닫힌 결과는 로그만 남기고 ack하며, 재처리는 사람이 원인을 확인한 뒤 합니다 |
| 기존 HTTP 엔드포인트와 배포 순서 | 쿠폰의 `/internal/usages/*/confirm`·`release`·`restore`와 Service는 지우지 않습니다. 소비자가 같은 Service를 부르고, 롤링 배포 중 옛 주문과 새 쿠폰이 함께 있거나 주문을 되돌릴 때 필요합니다. 주문 쪽 HTTP 전송 코드(`CouponAdapter.send`, `CouponReply.NotSent`)는 지웁니다. 배포는 쿠폰(소비자 추가, HTTP 유지) → 주문 순서이고, outbox 스키마·저장 본문이 그대로라 롤백은 주문을 이전 버전으로 되돌리면 됩니다(새·옛 주문이 같은 행을 번갈아 집어도 명령은 멱등이고 행 종료는 조건부). 세 엔드포인트와 요청 DTO는 모든 주문 인스턴스가 새 버전이고 옛 방식 `SENDING` 행이 없을 때 다음 단계에서 지웁니다 |
| 실행 역할 | 쿠폰의 명령 소비자와 주문의 결과 소비자는 `@WorkerOnly`입니다 |

알려진 한계:

| 한계 | 지금 처리 |
|---|---|
| 쿠폰 명령 기록은 종료 30일 뒤 정리됩니다. 그 뒤에는 옛 명령을 다시 받아도 저장된 결과를 재생하지 못합니다(HTTP 때와 같음) | 주문이 결과를 30일 안에 반영한다고 봅니다. 쿠폰이 30일 넘게 죽어 있으면 사람이 대조합니다 |
| 확정 명령이 계속 DLT로 가면 주문은 `PAID`·쿠폰은 `RESERVED`에 남고 이후 취소의 복원이 `CONFIRM_PENDING`을 반복합니다 | 시도 10회째부터 `ALERT` 로그. `outbox`의 오래된 `PENDING`·`SENDING` 행이 대조 대상입니다. 자동 대조 작업은 없습니다 |
| 영구 오류 명령은 기한마다 DLT 기록을 새로 만듭니다 | 재발행을 멈추는 상한은 두지 않습니다. 사람이 행을 닫거나 원인을 고칩니다 |
| 오래 막힌 행이 배치 한도를 먼저 차지해 새 행 발행이 늦을 수 있습니다 | 한 번에 20건을 집고 가득 차면 이어서 집습니다 |
| `commandId`는 DB 자동 증가 값이라 DB 스냅샷을 되돌리면 재사용될 수 있습니다 | 결과는 `usageId`·`orderId`·`type`도 같아야 반영합니다 |
| 결과가 릴레이의 「결과 기한」 기록보다 먼저 반영되는 드문 경쟁에서는 그 발행의 시도 횟수가 집계되지 않습니다. 빠른 `RETRY`가 이기면 `attempts`가 오르지 않아 10회째 `ALERT`도 나오지 않을 수 있습니다 | 행은 정상적으로 닫힙니다. `RETRY`가 계속되는 행은 오래된 `PENDING` 행과 `last_result`로 대조합니다 |
| `ALERT` 로그 문구가 「결과 대기」와 「복원이 확정을 기다림」을 구분하지 않습니다 | 사유는 `last_result`와 쿠폰 쪽 결과로 확인합니다 |
| DLT로 보낸 레코드 뒤에 같은 파티션의 정상 레코드가 없으면 오프셋이 커밋되지 않아 재기동 때 DLT가 한 번 더 쌓일 수 있습니다 | 기존 두 서비스와 같은 오류 처리기 관례입니다 |
| 시험이 보지 않는 것: 주문 서버가 여러 대일 때의 결과 파티션 배정, 쿠폰 DB 지연 중 중복 처리 동시성, 구·신 바이너리를 함께 띄운 롤백 | 결과 반영은 DB 조건부 갱신이라 서버가 달라도 같고, 동시성은 쿠폰 쪽 잠금·명령 기록과 기존 쿠폰 IT가 맡으며, 롤백은 `outbox` 스키마·저장 본문이 같고 명령이 멱등이며 행 종료가 조건부라 가능하다고 봅니다 |
| 결과 토픽 발행이 영구히 실패하면 쿠폰 명령 소비 파티션이 멈춥니다(쿠폰 DB는 이미 커밋된 뒤이고, 오류 처리기에 재시도 상한을 두지 않은 결정의 결과입니다) | 결과 발행·DB 장애는 복구되면 같은 명령을 다시 받아 저장된 결과를 재생하며 풀립니다. 소비 지연으로 감지합니다 |
| 릴레이가 한 번에 20건에 같은 30초 임대를 주므로 배치 뒤쪽 행은 첫 발행 전에 임대가 끝나 다른 작업자가 같은 `commandId`를 중복 발행할 수 있습니다 | 쿠폰이 `commandId`와 (`usageId`, 순번)·요청 해시로 멱등 처리해 결과는 같습니다 |
| 서명된 결과의 `kind`와 `outcome` 조합 모순은 검증하지 않고, 숫자 enum 값도 Jackson 기본 설정대로 허용합니다 | 서명한 생산자는 쿠폰 서비스 코드뿐이고 `kind`는 `UsageOutcome`에서 계산합니다 |
| 같은 서비스 토큰을 쓰는 API·워커 쌍 가운데 한쪽 토큰만 다르게 배포하면 기동 때 잡지 못하고 서명 오류 DLT 증가로 드러납니다 | 빈 값만 기동에서 막습니다. DLT 건수와 미결 `outbox` 행으로 감지합니다 |
| 메시지 키가 본문 `orderId`와 같은지 소비자가 검사하지 않습니다 | 서명이 토픽·키·본문을 함께 덮고 생산자는 우리 코드뿐입니다. 키는 처리 순서 용도라 어긋나도 정확성은 쿠폰 쪽 멱등·선행 상태 검사가 지킵니다 |

## 검색·랭킹의 장애 대응

- OpenSearch 장애(타임아웃·오류·서킷 `opensearch-search`·별칭 없음)일 때만 order 내부 검색(DB)으로 폴백하고 `source=DATABASE`를 표시합니다(색인 커서는 400, 한 글자 검색어는 빈 결과와 안내, 폴백도 불가면 503, `SearchApiIT`).
- order 재확인이 불가하면 색인 후보를 `verified=false`로 돌려주고, 되면 DB의 가격·상태가 정답이라 판매 중이 아니거나 가격 범위 밖인 후보를 뺍니다. order·OpenSearch 호출은 종류마다 타임아웃·동시 실행 상한·서킷(값은 `catalog.yml`)을 두고 넘으면 보내지 않습니다.
- 전체 재색인(worker 한 대)은 소비 정지가 60초 안에 끝나지 않으면 시작하지 않고, 새 인덱스를 DB 스캔으로 채워 건수를 대조한 뒤 별칭을 한 요청으로 바꾸고 소비를 재개합니다. 거절 항목이 있거나 스캔이 실패하면 새 인덱스를 지우고 옛 인덱스를 유지하며, 별칭이 없으면(첫 배포) 사건 소비는 재시도로 기다리고 worker가 부트스트랩 재색인을 합니다(`ReindexProductsServiceIT`, `BootstrapReindexIT`).
- 인기 스냅샷은 논리 만료(10초) 뒤 낡은 값을 주며 갱신은 단일 비행·분산 락으로 한 번만 하고, 만든 지 60초(`hardTtl`)가 지났거나 없으면 DB로 대신 읽지 않고 503입니다. Redis가 끊기면 마지막 정상 값을 `hardTtl`까지 로컬에서 줍니다(`PopularSnapshotHotKeyIT`, `PopularSnapshotRedisOutageIT`).
- 랭킹 Redis가 쿠폰 Redis와 같은 접속 대상이거나 `noeviction`이 아니면 기동을 거절하고, 메모리가 차 쓰기가 OOM이면 `ALERT` 로그와 함께 소비가 멈춥니다(`RankingRedisGuardStartupTest`).

알려진 한계:

- 재구축은 DB를 읽는 시점에 걸친 사건을 중복하거나 빠뜨릴 수 있어 걸친 수만큼의 오차가 다음 재구축에서 수렴합니다. 유실이 한 상품에 몰리면 오차 상한이 없고 주기 대사 없이 재구축이 유일한 보정입니다.
- 배포 순서 계약: 품목·`paidAt`을 싣는 order를 먼저, 랭킹은 재구축이 끝난 뒤 공개합니다. `order-events`에는 서명이 없어 위조 사건을 가리지 못하고(Kafka 쓰기 통제는 인프라 몫), 랭킹 Redis 메모리가 차면 소비가 멈추며 OOM 재현 시험은 없습니다.
- 재색인 중에는 색인이 늦어지고(검색은 옛 별칭으로 정상) 오프셋 재생이 없으며, 기존 상품은 첫 배포 뒤 부트스트랩 재색인이 필요하고 별칭이 있는데 어긋난 인덱스는 자동 대사하지 않습니다(주기 재색인은 `catalog.indexing.scheduled-reindex-enabled`).
- 재확인이 불가하면 색인 값 그대로(`verified=false`)이고 정렬은 늘 색인 기준이라 가격순이 어긋날 수 있으며, 이미 예약된 주문의 승인 시점 판매 상태는 다시 확인하지 않습니다.
