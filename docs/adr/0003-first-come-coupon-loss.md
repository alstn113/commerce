---
status: accepted
date: 2026-11-26
---

# 0003. Redis나 큐를 잃어도 선착순 한도와 1인 1장이 깨지지 않게 한다

> **결론:** 선착순 쿠폰은 Redis Lua로 먼저 거르되 **한도와 1인 1장의 최종 판정은 DB**입니다. 202는 DB 접수가 끝난 뒤에만 내고, 발급은 Kafka 소비자가 「한도 조건부 증가 + `UNIQUE`」로 정합니다. Redis 키를 잃으면 접수를 닫고 DB 기준으로 다시 엽니다. 장애·유실 재현 시험 8개로 확인했고, **선착순 부하 수치는 없습니다.**

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 2~3 ([트래픽 가정](../traffic-assumptions.md)). 몇 초 안에 평소의 약 100배가 몰리는 이벤트를 가정 `[가정]`
- 공개 사례의 몰림은 1,111명 한도가 1.89초에 끝난 정도입니다 ([트래픽 가정](../traffic-assumptions.md) 3절). 발급 통계 행 하나를 요청마다 올리는 구조는 재고 쪽에서 상품 하나에 몰렸을 때 본 처리량(약 160~250회/초 `[측정]`, 흐름 전체 기준)과 비슷한 벽에 걸릴 수 있다고 봤습니다 `[가정]`. 이 행의 상한은 따로 재지 않았습니다.
- 그래서 앞에서 Redis로 거르되, Redis는 **빠른 거름망**이고 원장은 DB로 둡니다. 공개 사례에서도 Redis 카운터를 레플리카에서 읽다 한도를 넘거나, 성공 응답을 주고 나중에 발급이 안 되는 틈이 문제였습니다.
- **신호:** 실제 관찰이 아니라 「Redis 키를 잃거나 큐 발행이 실패하면 한도·1인 1장이 어떻게 되나」라는 실패 가정입니다 `[가정]`.

## 고려한 선택지 (Considered Options)

- A. DB만: 요청마다 한도 조건부 증가
- B. Redis `SADD`·`INCR`을 따로 + 큐 발행이 실패하면 Redis를 되돌림
- **C. Lua 한 번 판정 + DB 접수 뒤에만 202 + 큐 + DB 최종 + 키 유실 시 닫고 DB 기준 재구축**
- D. Redis를 원장으로, DB는 기록만

## 결정 (Decision Outcome)

고른 선택지: "C. Lua 한 번 판정 + DB 접수 뒤에만 202 + 큐 + DB 최종 + 키 유실 시 닫고 DB 기준 재구축".

| 단계 | 하는 일 |
|---|---|
| 1 거르기 | Lua 한 번에 「이미 응모? → 한도? → 당첨 기록」을 판정. 키 셋이 같은 슬롯(`fc:{템플릿}:…`) |
| 2 접수 | 당첨이면 DB에 `ACCEPTED`로 기록하고 큐 발행 → 202. DB 기록이 안 되면 202를 내지 않음. **발행이 실패해도 Redis를 되돌리지 않음** |
| 3 재발행·복구 | 결과 없는 접수를 배치가 다시 발행. Redis 이벤트 키가 없으면 DB의 접수자로 다시 엶 |
| 4 최종 발급 | 소비자가 한도 조건부 증가(`coupon_template_stats`)와 1인 1장 `UNIQUE`(`user_coupons.issue_key`)로 결정. 한도를 넘으면 `REJECTED`, 한 번 `ISSUED`가 된 결과는 늦은 중복 처리로 뒤집지 않음 |

- **이유:** Redis가 틀리거나 비어도 DB 조건이 마지막에 한도를 지키므로, Redis의 오차는 「덜 팔림」이나 「나중에 거절」로만 나타납니다.
- **202의 뜻:** 「발급 완료」가 아니라 「접수 완료」입니다. 결과는 `PENDING` → `ISSUED`/`REJECTED`로 조회합니다.
- 3단계(응모 앞의 대기열, 서버별 속도 제한)는 `services/coupon/app/src/test/kotlin/com/commerce/coupon/firstcome/application/WaitingRoomIT.kt`가 다루고 이 문서의 범위 밖입니다.

### 확인 방법 (Confirmation)

- 원천: `services/coupon/app/src/test/kotlin/com/commerce/coupon/firstcome/application/FirstComeCouponIT.kt` (시험 13개)

`FirstComeCouponIT` 13개 중 **8개가 장애·유실 재현**입니다(이 문서의 분류). Redis는 컨테이너에서 `redis-cli`로 키를 지우거나 값을 되돌려 장애 조치·유실을 흉내 냅니다.

| 재현하는 장애 | 시험 이름 |
|---|---|
| Redis 장애 조치로 순번이 되돌아감 → 한도 넘게 접수 | `Redis 장애 조치로 순번이 예전 값으로 돌아가 한도보다 많이 접수돼도 DB가 막아 한도만큼만 발급하고 나머지는 거절로 남긴다` |
| 접수됐는데 큐에 못 들어감 | `접수됐는데 큐에 못 들어간 응모는 재발행 배치가 DB 접수 기록에서 다시 보내 발급한다` |
| Redis에 이벤트가 안 열림 | `Redis에 이벤트가 안 열렸으면 복구 배치가 DB 기준으로 다시 연다` |
| 늦게 온 중복 처리 | `한 번 발급된 결과는 늦게 온 중복 처리가 거절로 덮지 않는다` |
| Redis 전체 유실 | `Redis를 통째로 잃어도 DB 기준으로 다시 열어 한도를 넘는 접수를 받지 않는다` |
| Redis엔 당첨, DB엔 접수 없음 | `Redis엔 당첨인데 DB 접수가 없으면 같은 사람의 재시도로 이어서 접수한다` |
| 순번 키만 유실 | `순번 키만 잃으면 0부터 세지 않고 닫았다가 복구 배치가 DB 기준으로 다시 연다` |
| 당첨 기록만 유실 | `당첨 기록만 잃으면 닫았다가 복구 배치가 DB 기준으로 다시 연다` |

나머지 5개: 한도 3에 동시 20명이 응모하면 정확히 3장(`한도 3에 20명이 동시에 응모하면 3명만 접수되고 큐를 거쳐 정확히 3장 발급된다`), 같은 사람의 두 번째 응모 거절(1인 1장, `같은 사람이 두 번 응모하면 두 번째는 이미 응모로 거절한다`), 동기 발급 우회 금지, 남의 명의 응모 401, 당첨 기록 해시의 만료 시각.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. DB만: 요청마다 한도 조건부 증가

- 좋음: 정확함
- 나쁨: 몰림이 한 행에 줄을 섬
- 근거: 시험하지 않음. 재고가 같은 구조이고 거기서 한 행 상한을 쟀음

### B. Redis `SADD`·`INCR`을 따로 + 큐 발행이 실패하면 Redis를 되돌림

- **첫 구현이었음.**
- 나쁨: 두 명령 사이나 되돌리는 도중 끊기면 응모자가 갇히거나 어긋난다고 판단 `[판단]`
- 근거: 저장소 이력: 첫 구현 뒤 설계 검토를 거쳐 아래 C로 바뀜

### C. Lua 한 번 판정 + DB 접수 뒤에만 202 + 큐 + DB 최종 + 키 유실 시 닫고 DB 기준 재구축

- 판단: 채택
- 근거: 위 「확인 방법」

### D. Redis를 원장으로, DB는 기록만

- 좋음: 가장 빠름 `[판단]`
- 나쁨: Redis를 잃으면 한도·당첨자가 사라짐 `[판단]`
- 근거: 시험하지 않음

## 한계와 더 볼 것 (More Information)

- **큐 유실 시험의 범위:** DB에 `ACCEPTED` 기록을 직접 넣고 재발행을 확인합니다. 실제 Kafka 발행 실패부터 202 응답까지의 경로는 이 시험으로 검증하지 않습니다.
- **부하 수치가 없습니다.** 응모 초당 500회를 20초 보내 발급 소비 상한을 재는 스크립트(`tests/load/checks/first-come-coupon.sh`)는 있으나 결과를 싣지 않았습니다. 이 스크립트의 마지막 집계는 지금 스키마에 없는 `coupon_templates.issued_count`를 읽어 그대로는 끝까지 돌지 않습니다. 이 문서의 근거는 재현 시험뿐입니다.
- 시험 규모가 작습니다(한도 1~10, 동시 응모 최대 20). 동시성과 복구 동작을 확인한 것이고 처리량이 아닙니다.
- 장애 조치·유실은 키를 직접 지워 흉내 낸 것입니다. 실제 Redis 복제·클러스터 장애 조치는 재현하지 않았습니다.
- Redis를 잃은 뒤에는 **한도보다 많은 202가 나갈 수 있고**, 그 응모자는 나중에 `REJECTED`를 받습니다(첫 번째 행 시험). 「성공 응답 뒤 쿠폰 없음」을 없앤 것이 아니라, 접수(202)와 발급을 구분하고 결과를 조회하게 한 것입니다.
- 한 템플릿의 발급 속도는 소비자 한 개(템플릿 키 = 한 파티션)의 속도로 제한됩니다. 대기열 입장 속도 설정(`admit-per-second: 500`)은 그 속도의 어림입니다 `[가정]`.

코드 위치:

| 단계 | 위치 |
|---|---|
| 1 거르기 | `services/coupon/infra/src/main/kotlin/com/commerce/coupon/firstcome/infra/redis/RedisFirstComeGate.kt` |
| 2 접수 | `services/coupon/core/src/main/kotlin/com/commerce/coupon/firstcome/application/EnterFirstComeService.kt` |
| 3 재발행·복구 | `services/coupon/core/src/main/kotlin/com/commerce/coupon/firstcome/application/RepublishFirstComeService.kt` |
| 4 최종 발급 | `services/coupon/core/src/main/kotlin/com/commerce/coupon/firstcome/application/IssueFirstComeService.kt`, `services/coupon/infra/src/main/kotlin/com/commerce/coupon/common/infra/persistence/repository/CouponTemplateQueryRepository.kt` |
