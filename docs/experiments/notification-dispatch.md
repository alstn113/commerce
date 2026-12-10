# 알림 작업 분담과 공용 발송 한도를 검증

보고서 09편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

발송 작업 51건을 만들고 첫 실행을 모의 업체 호출에서 멈춘 동안 두 번째 실행이 남은 한 건을 가져가게 합니다. 공용 한도는 Valkey 연결 두 개에서 같은 키로 1초 안에 20번 요청하고 초당 두 건만 허용하도록 설정합니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:notification:boot:integrationTest --tests '*DispatchNotificationsServiceIT' --tests '*OrderEventListenerIT' \
  :services:notification:infra:integrationTest --tests '*RedisNotificationSendLimiterIT'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

발송 호출 51회와 업체 접수 상태 51건이 일치합니다. 두 Valkey 연결에 걸쳐 한도 요청은 두 건만 통과합니다. 기존 시험은 주문 이벤트 중복 수신과 업체가 접수한 뒤 응답을 잃은 경우를 함께 다룹니다.

- `DispatchNotificationsServiceIT` 4건 통과.
- `OrderEventListenerIT` 6건 통과.
- `RedisNotificationSendLimiterIT` 2건 통과.

## 범위

작업 분담은 한 알림 서비스 프로세스의 서로 다른 실행으로 재현합니다. 실제 업체 TPS와 다중 프로세스의 장시간 처리량은 측정하지 않습니다.

## 추가 검증 코드

- [DispatchNotificationsServiceIT.kt](../../services/notification/boot/src/integrationTest/kotlin/com/commerce/notification/application/DispatchNotificationsServiceIT.kt)
- [FakeMessageVendorClient.kt](../../services/notification/boot/src/integrationTest/kotlin/com/commerce/notification/infra/sender/FakeMessageVendorClient.kt)
- [RedisNotificationSendLimiterIT.kt](../../services/notification/infra/src/integrationTest/kotlin/com/commerce/notification/infra/sender/RedisNotificationSendLimiterIT.kt)
