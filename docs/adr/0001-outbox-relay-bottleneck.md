---
status: accepted
date: 2026-11-26
---

# 0001. 릴레이 작업자를 늘렸더니 주문 API가 느려졌다

> **결론:** outbox 릴레이를 「집기(짧은 트랜잭션) → 보내기(트랜잭션 밖) → 기록(짧은 트랜잭션)」 세 단계로 나눴습니다. k6 목표 초당 300회·작업자 4개에서 주문 p99가 4.94초 → 102ms로 내려갔습니다. **원인은 추정입니다**(보내는 동안 DB 커넥션을 쥐었을 것). 수치는 모두 HTTP로 보내던 시절의 노트북 1대 측정입니다.

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 0~1. 결제 흐름 초당 수백 회 `[가정]` ([트래픽 가정](../traffic-assumptions.md))
- 주문 상태가 바뀔 때(승인·취소·만료) order는 상태와 「쿠폰에 알릴 일」을 한 트랜잭션에 outbox 행으로 남기고, 릴레이가 이 행을 쿠폰 서비스에 전달합니다.
- 당시 릴레이는 행마다 트랜잭션을 열고, **쿠폰 서비스의 HTTP 응답을 기다리는 동안** 행 잠금과 DB 커넥션을 쥐었습니다. 커넥션 풀 최대는 10이었습니다(측정 시점 기본값).
- **신호:** 작업자 1개로 초당 200회부터 끝난 뒤 outbox 대기가 쌓이기 시작해(1,590) 작업자를 4개로 늘렸더니, 처리량은 오르지 않고 주문 p99만 16ms → 320ms가 됐습니다.

## 고려한 선택지 (Considered Options)

- A. 작업자 1개로 되돌림
- B. 커넥션 풀만 키움
- **C. 집기 → 보내기 → 기록**

## 결정 (Decision Outcome)

고른 선택지: "C. 집기 → 보내기 → 기록".

| 단계 | 하는 일 |
|---|---|
| 집기 | 짧은 트랜잭션에서 `FOR UPDATE SKIP LOCKED`로 행을 잡고 `SENDING` + 임대 토큰·기한(30초)을 적고 커밋 |
| 보내기 | 트랜잭션·커넥션 없이 전송 |
| 기록 | 행마다 짧은 트랜잭션. 임대 토큰이 아직 내 것일 때만 결과를 반영 |

- **이유:** 외부 호출 시간이 커넥션·잠금 점유 시간에 들어가지 않으면 작업자를 늘려도 요청 경로가 쓸 커넥션을 덜 빼앗는다고 봤습니다 `[추정]`.

### 결과 (Consequences)

- 나쁜 점(대가): 보내다 죽은 작업자의 행은 임대가 끝나면 같은 명령이 다시 나갑니다. 받는 쪽이 멱등이어야 하고, 쿠폰 쪽은 멱등으로 처리합니다.

### 확인 방법 (Confirmation)

- 측정일: 2026-11-26 (노트북 1대, k6 `constant-arrival-rate` 30초)
- 원천: [tests/load/README.md](../../tests/load/README.md) 「결과」 「릴레이 분리 뒤」

목표 도착률은 k6가 시작하도록 설정한 초당 회차 수이고(실제로 시작하지 못한 회차는 「드롭」), 한 회는 쿠폰 발급 → 주문 → 결제 승인까지 HTTP 6번입니다. 「드롭」은 k6가 시작하지 못한 회차입니다.

| 구분 | 릴레이 | 목표(회/초) | 실제 완료(회/초) | 주문 p99 | 끝난 뒤 outbox 대기 |
|---|---|---|---|---|---|
| 분리 전 | 1 | 200 | 197 | 16ms | 1,590 |
| 분리 전 | 4 | 200 | 184 (드롭 289) | 320ms | 4,525 |
| 분리 전 | 4 | 300 | 183 (드롭 2,644) | 4.94s | 9,866 |
| 분리 뒤 | 1 | 200 | 197 | 26ms | 301 |
| 분리 뒤 | 4 | 200 | 196 | 68ms | 529 |
| 분리 뒤 | 4 | 300 | 294 (드롭 45) | 102ms | 6,504 |

- 모든 실행에서 정합성 위반 0 (재고 불일치 0, `PAID`인데 승인 아님 0, 실패 outbox 0).
- 같은 코드끼리도 주문 p99가 2.6~6.9배 흔들린 측정이 있어(같은 파일 「전환 전·뒤 번갈아 비교」), 이 표에서 말하는 것은 20~48배 차이(16 → 320ms, 4.94s → 102ms)뿐입니다.
- 임대 동작 시험(`services/order/app/src/test/kotlin/com/commerce/order/payment/application/RelayCouponCommandsServiceIT.kt`): `보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 보낸다`, `임대를 빼앗긴 늦은 작업자의 기록은 버려 닫힌 행을 다시 열지 않는다`.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. 작업자 1개로 되돌림

- 기대: 요청 경로 보호
- 좋음: 주문 p99는 낮음(200회: 16ms)
- 나쁨: 백로그가 쌓임(200회 1,590, 400회 9,284)
- 근거: 측정함 (분리 전 표, 작업자 1)

### B. 커넥션 풀만 키움

- 기대: 점유를 풀로 흡수
- 나쁨: 점유 시간이 외부 응답 시간에 묶인 채 남아 증상만 미룬다고 봄 `[판단]`
- 근거: 시험하지 않음. 풀 크기를 바꿔 다시 재는 스크립트(`tests/load/checks/flow-rounds.sh`)는 있으나 결과를 싣지 않음

### C. 집기 → 보내기 → 기록

- 기대: 보내는 동안 커넥션·잠금을 쥐지 않음
- 판단: 채택
- 근거: 위 「확인 방법」

## 한계와 더 볼 것 (More Information)

- **원인은 추정입니다.** 커넥션 점유를 직접 재서 확인하지 않았고, 구조를 나눈 뒤 같은 조건에서 지연이 내려간 결과로 미루어 본 것입니다.
- 위 수치는 HTTP 릴레이 시절 값입니다. Kafka 전환 뒤 값은 싣지 않았습니다.
- 분리 뒤에도 부하 중에는 릴레이가 승인을 따라가지 못합니다(300회에서 작업자 1개 5,841, 4개 6,504가 남음). 노트북 1대에서 서비스와 CPU를 나눠 써서 작업자를 늘린 효과를 더 가를 수 없었습니다.
- 첫 4개 작업자 측정은 측정 중 컴퓨터가 잠들어 버리고 다시 쟀습니다.
- 「목표 초당 300회」는 부하 도구의 목표 도착률이지 운영 처리량이 아닙니다.
- **지금 코드:** 쿠폰 확정·해제·복원 전달을 2026-11-27에 HTTP에서 Kafka 명령으로 바꿨고, 세 단계 구조는 그대로입니다.

코드 위치:

| 역할 | 위치 |
|---|---|
| 세 단계 흐름 | `services/order/core/src/main/kotlin/com/commerce/order/payment/application/RelayCouponCommandsService.kt` |
| 집기 쿼리 (`pickDue`, `pickExpiredLeases`) | `services/order/infra/src/main/kotlin/com/commerce/order/outbox/infra/persistence/repository/CouponCommandJpaRepository.kt` |
| 임대 30초 | `services/order/core/src/main/kotlin/com/commerce/order/outbox/application/Lease.kt` |
| 작업자 수 (`relayWorkers`, 기본 1) | `services/order/app/src/main/kotlin/com/commerce/order/payment/presentation/scheduler/RelayCouponCommandsScheduler.kt` |
