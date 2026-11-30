---
status: accepted
date: 2026-11-26
---

# 0005. 알림 지연을 쫓다 찾은 「집기 쿼리」 낭비와 함께 넣은 세 변경

> **결론:** 알림 지연 p50이 17.1초였고, 사건을 묶음으로 발행하기만 하면 오히려 나빠졌습니다. `EXPLAIN ANALYZE`로 보니 사건 50건을 집으려고 15,049행을 읽고 있었습니다(쿼리 낭비는 입증, 지연의 주원인이었는지는 따로 재지 않음). `(status, id)` 인덱스 + 상태별 두 쿼리 + 묶음 발행 **세 변경을 함께** 넣어 목표 초당 200회에서 알림 지연 p50이 17.1초 → 4.5초, 끝난 뒤 사건 대기가 2,351 → 0이 됐습니다. **세 변경의 몫은 따로 재지 않았고, 초당 300회에서는 대기가 남았습니다.**

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 0~1. 결제 흐름 초당 수백 회 `[가정]` ([트래픽 가정](../traffic-assumptions.md))
- 알림 서비스를 붙이자 주문 사건(`order_events`)을 Kafka로 내보내는 릴레이가 새 병목이 됐습니다. 사건을 한 건씩 기다리며 발행했습니다.
- **신호:** 초당 200회에서 알림 지연(사건 발생 → 업체 발송 완료) p50 17.1초 / p99 19.7초, 끝난 뒤 사건 대기 2,351. 초당 400회에서는 p50 40.3초까지 늘었습니다.
- 중간에 묶음 발행만 넣었을 때 200회 주문 p99가 650ms로 **나빠졌습니다.** 그래서 처리량이 아니라 쿼리를 의심했습니다.

## 고려한 선택지 (Considered Options)

- A. 묶음 발행만
- B. 릴레이 작업자·주기를 늘림
- **C. `(status, id)` 인덱스 + 상태별 두 쿼리 + 묶음 발행**

## 결정 (Decision Outcome)

고른 선택지: "C. `(status, id)` 인덱스 + 상태별 두 쿼리 + 묶음 발행".

- **원인:** `WHERE (status = 'PENDING' AND …) OR (status = 'SENDING' AND …) ORDER BY id LIMIT 50`이 PK를 처음부터 훑어, 이미 발행이 끝난 행까지 읽고 잠갔다 풀었습니다. 50건을 집는 데 15,049행(EXPLAIN ANALYZE 3.9ms)이었습니다.
- **고침:** `OR` 하나를 「임대가 끝난 `SENDING`」과 「시각이 된 `PENDING`」 두 쿼리로 나눠 각각 `(status, id)` 인덱스를 타게 했습니다. 50건을 50행만 읽습니다(0.21ms). 같은 모양의 쿠폰 outbox·알림 발송 쿼리도 함께 고쳤습니다.
- **묶음 발행:** 한 묶음(50건)을 한꺼번에 보내고 응답을 모아 기다립니다. 같은 주문의 앞 사건이 발행되기 전에는 뒤 사건을 집지 않아(`NOT EXISTS`) 주문별 순서는 지킵니다.

### 확인 방법 (Confirmation)

- 측정일: 2026-11-26 (노트북 1대, 릴레이 작업자 4개, 가짜 문자 업체)
- 원천: [tests/load/README.md](../../tests/load/README.md) 「알림까지 넣은 뒤」

| 구분 | 목표(회/초) | 실제 완료(회/초) | 주문 p99 | 끝난 뒤 쿠폰 outbox / 사건 대기 | 알림 지연 p50 / p99 |
|---|---|---|---|---|---|
| 처음 | 200 | 196 | 78ms | 967 / 2,351 | 17.1s / 19.7s |
| 처음 | 300 | 269 (드롭 464) | 435ms | 6,144 / 8,438 | 18.7s / 46.0s |
| 처음 | 400 | 291 (드롭 1,885) | 1.26s | 12,100 / 15,304 | 40.3s / 68.0s |
| 인덱스 + 묶음 | 200 | 197 | 55ms | **0 / 0** | **4.5s / 6.0s** |
| 인덱스 + 묶음 | 300 | 287 (드롭 189) | 247ms | 5,072 / 3,215 | 5.4s / 20.6s |
| 인덱스 + 묶음 | 400 | 292 (드롭 1,792) | 1.26s | 10,540 / 7,023 | 18.4s / 38.6s |

- 모든 실행에서 정합성 위반 0, 알림 서비스의 inbox 수가 발행된 사건 수와 같았습니다(중복 0).
- 집기 쿼리를 옛 모양과 새 모양으로 비교해 보는 스크립트: `tests/load/checks/old-claim-query.sh` (발행이 끝난 행 1만·10만 개 뒤에서 `EXPLAIN ANALYZE`). 결과는 싣지 않았습니다.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. 묶음 발행만

- 좋음: 발행 대기는 줄음
- 나쁨: 이것만 넣었을 때 200회 주문 p99가 650ms로 나빠짐(관찰). 같은 때 `EXPLAIN ANALYZE`에서 집기 쿼리가 50건에 15,049행을 읽는 낭비를 확인했고, 악화의 원인이 그것이라고는 따로 재지 않음
- 근거: 측정함 (중간 관찰, 위 배경)

### B. 릴레이 작업자·주기를 늘림

- 나쁨: 실행 계획이 문제라면 느린 쿼리를 더 자주 부르게 됨 `[추정]`
- 근거: 시험하지 않음

### C. `(status, id)` 인덱스 + 상태별 두 쿼리 + 묶음 발행

- 판단: 채택
- 근거: 위 「확인 방법」

## 한계와 더 볼 것 (More Information)

- **세 변경을 함께 넣은 결과입니다.** 인덱스, 상태별 쿼리, 묶음 발행 각각의 몫은 따로 재지 않았습니다. 묶음 발행만 넣은 중간 관찰(나빠짐)만 있습니다.
- **초당 300회 이상에서는 대기가 남습니다**(300회: 사건 대기 3,215). 원인 하나를 고친 것이지 부하 중 릴레이 처리량 문제를 전부 푼 것이 아닙니다.
- 이후 구조를 바꾼 뒤 같은 조건(200회)을 다시 재자 알림 지연 p50이 5.0초(측정 시작 때 1분 부하 평균 3.4)였고, 다른 빌드를 같이 돌린 판(부하 평균 9.7)은 24.3초였습니다. 같은 코드끼리도 주문 p99가 2.6~6.9배 흔들린 측정이 있어 노트북 값은 큰 차이만 믿습니다.
- `EXPLAIN` 수치(15,049행, 3.9 → 0.21ms)는 그 시점 테이블 상태의 값이고 백로그·발행 끝난 행 수에 따라 달라집니다.
- 알림 지연은 가짜 업체까지의 값이며, 실제 문자·푸시 업체 지연은 포함하지 않습니다.

코드 위치:

| 역할 | 위치 |
|---|---|
| 상태별 두 쿼리 (주문 사건) | `services/order/infra/src/main/kotlin/com/commerce/order/outbox/infra/persistence/repository/OrderEventJpaRepository.kt` (`pickExpiredLeases`, `pickDue`) |
| 쿠폰 명령 · 알림 | `CouponCommandJpaRepository.kt`(같은 디렉터리), `services/notification/infra/src/main/kotlin/com/commerce/notification/infra/persistence/repository/NotificationJpaRepository.kt` |
| 인덱스 | `services/order/infra/src/main/resources/db/migration/V1__init.sql`의 `idx_order_events_status_id`·`idx_coupon_commands_status_id`, `services/notification/infra/src/main/resources/db/migration/V1__init.sql`의 `idx_notifications_status_id` |
| 묶음 발행 | `services/order/core/src/main/kotlin/com/commerce/order/outbox/application/RelayOrderEventsService.kt` |
