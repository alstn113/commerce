# 알림 데이터 모델

[데이터 소유권과 서비스 간 참조](../04-data.md)

`notification_db`는 Kafka에서 받은 주문 이벤트와 고객에게 보낼 알림을 보관합니다. 수신 코드가 두 기록을 같은 트랜잭션에서 저장하며, 발송 워커는 저장된 알림을 별도로 처리합니다. [초기 DDL](../../../services/notification/infra/src/main/resources/db/migration/V1__init.sql)

## 수신 기록과 발송 작업

```mermaid
erDiagram
    inbox |o..o| notifications : "event_id"

    inbox {
        varchar event_id PK
        bigint order_id
        varchar event_type
        datetime occurred_at
        datetime received_at
    }
    notifications {
        bigint id PK
        varchar event_id UK
        bigint user_id
        bigint order_id
        varchar event_type
        varchar message
        datetime occurred_at
        datetime created_at
        varchar status
        int attempts
        datetime next_attempt_at
        varchar lease_token
        datetime lease_until
        datetime provider_accepted_at
        varchar provider_message_id
        varchar last_error
    }
```

- **수신 기록(`inbox`).** `event_id` 기본 키로 같은 주문 이벤트를 두 번 받았는지 판단합니다. 처음 받은 이벤트만 알림 내용을 만들고, 지원하는 메시지 템플릿이 있으면 `notifications` 한 행을 저장합니다. 알림의 `event_id`도 유일합니다. 그림은 저장 이후의 조회 관계를 보여 줍니다. 알림을 만들지 않는 이벤트가 있고 수신 기록과 알림을 따로 정리하므로 어느 한쪽 행만 남을 수 있습니다. DB에 선언한 외래 키는 없습니다. [이벤트 수신](../../../services/notification/core/src/main/kotlin/com/commerce/notification/application/ReceiveOrderEventService.kt) · [메시지 템플릿](../../../services/notification/core/src/main/kotlin/com/commerce/notification/domain/MessageTemplates.kt) · [수신 저장과 정리](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/persistence/repository/InboxJpaRepository.kt)
- **알림(`notifications`).** 고객의 알림 목록에 쓰는 메시지와 발송 작업의 상태를 한 행에 둡니다. 발송 워커는 짧은 트랜잭션으로 행을 `CLAIMED`로 가져와 임대 토큰을 남깁니다. 업체를 호출하기 직전에 `SENDING`으로 바꾸고, 호출이 끝나면 자기 토큰을 가진 행에 결과를 기록합니다. 임대가 만료된 `CLAIMED`는 다시 가져오고, 만료된 `SENDING`은 업체 접수 여부를 알 수 없어 `UNKNOWN`으로 옮깁니다. [행 가져오기와 임대 회수](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/persistence/NotificationPersistenceAdapter.kt) · [발송 처리](../../../services/notification/core/src/main/kotlin/com/commerce/notification/application/DispatchNotificationsService.kt)
- **발송 한도와 재시도.** 워커는 Redis에서 업체 한도를 확인하고, 지금 호출할 수 없으면 `next_attempt_at`을 조정합니다. 업체 요청 실패는 실패 유형에 따라 `PENDING`으로 되돌리거나 `DEAD`, `UNKNOWN`으로 남깁니다. `attempts`에는 발송 결과 처리와 일부 만료 처리가 반영됩니다. 단순히 임대를 얻었거나 한도 때문에 미룬 횟수는 포함하지 않습니다. [발송량 제한](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/sender/RedisNotificationSendLimiter.kt) · [발송 상태 갱신](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/persistence/repository/NotificationQueryRepository.kt)

## 외부 참조와 운영 테이블

- `inbox.event_id`와 `notifications.event_id`는 order 서비스가 발행한 주문 이벤트의 ID입니다. `order_id`는 order 서비스의 주문 ID이며 `notifications.user_id`는 user 서비스의 고객 ID입니다. 발송 워커는 고객 ID로 모의 알림톡을 호출하거나, SES 발송 시 이메일 주소를 user 서비스에서 조회합니다.
- `provider_message_id`는 발송 업체가 돌려준 접수 ID입니다. 모의 알림톡에는 주문 `event_id`를 요청 멱등키로 보냅니다. SES 어댑터의 발송 요청에는 이 키를 전달하지 않습니다. [모의 알림톡 호출](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/sender/AlimtalkMessageVendorClient.kt) · [SES 호출](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/sender/SesMessageVendorClient.kt)
- `shedlock`의 기본 키 `name`과 `lock_until`, `locked_at`, `locked_by`는 정리 스케줄러 임대 기록입니다. 발송 스케줄러는 여러 워커에서 실행되고 발송 행별 임대로 작업을 나눕니다. [알림 스케줄러](../../../services/notification/worker/src/main/kotlin/com/commerce/notification/presentation/scheduler/NotificationScheduler.kt)

## 용어와 구조 검토

- 업체가 요청을 받으면 DB에 `ACCEPTED`와 `provider_accepted_at`을 기록합니다. 기존 HTTP 응답에서는 접수 확인을 `SENT`로 내려줍니다. 수신자 도달 여부는 이 테이블에 들어오지 않습니다. 실제 도달 상태를 도입할 때 업체 접수와 결과 통지를 분리할 수 있습니다.
- `event_type`은 주문 이벤트 유형입니다. HTTP 응답 필드는 `type`입니다. 발송 채널을 나타내는 컬럼은 현재 없고, 실행 프로필에 따라 어댑터를 고릅니다. 여러 채널을 함께 제공한다면 발송 행을 별도로 만들고 `(event_id, channel)`이나 수신 대상을 포함하는 키를 검토해야 합니다. 지금처럼 이벤트당 발송 한 건이면 고객 알림과 발송 상태를 한 행에 둘 수 있습니다.
- 수신 기록은 `received_at`, 완료된 알림(`ACCEPTED`, `DEAD`)은 `next_attempt_at` 기준으로 90일을 적용합니다. `UNKNOWN` 발송 행은 보관합니다. 수신 기록만 사라졌다면 DB가 같은 이벤트의 발송 행을 그대로 보존합니다. 발생한 지 90일이 지난 이벤트는 처음 도착했더라도 발송 없이 소비를 완료합니다. [이벤트 수신](../../../services/notification/core/src/main/kotlin/com/commerce/notification/application/ReceiveOrderEventService.kt) · [정리 서비스](../../../services/notification/core/src/main/kotlin/com/commerce/notification/application/PurgeNotificationsService.kt)
- 만료된 임대를 찾는 쿼리는 `status`와 `lease_until`로 거른 뒤 ID 순으로 가져옵니다. 미만료 행 30,000개와 만료 행 1개를 넣은 MySQL 8.4 시험에서 기존 PK 스캔은 30,001행에 접근했고, 추가한 `(status, lease_until)` 인덱스로 범위 스캔 1행과 정렬이 발생했습니다. 이 결과는 시험에 사용한 데이터 분포의 실행 계획입니다. [임대 만료 조회](../../../services/notification/infra/src/main/kotlin/com/commerce/notification/infra/persistence/repository/NotificationJpaRepository.kt) · [알림 초기 스키마](../../../services/notification/infra/src/main/resources/db/migration/V1__init.sql)
