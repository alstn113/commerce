---
status: accepted
date: 2026-11-28
---

# 0004. 인기 순위 키 하나가 만료될 때 갱신이 한꺼번에 몰리지 않게 한다

> **결론:** TTL에 지터만 넣으면 여러 키의 만료를 흩을 뿐, **키 하나가 만료되는 순간** 동시 요청이 겹치면 그 수만큼 갱신이 일어날 수 있습니다(빈 캐시에서 로더 200개를 일부러 겹친 재현: 200번). 그래서 논리 만료 + 낡은 값 반환 + 단일 비행 + 분산 락 + 로컬 캐시를 조합했고, 같은 규모의 동시 200개에서 갱신 호출은 1번이었습니다(락 기한이 지나면 두 번째 갱신은 시작될 수 있습니다). **두 숫자는 조건이 다른 시험 값입니다.**

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 쓰기 단계(0~3)와 별개의 읽기 핫 키. 인기 조회 피크 초당 1,000회 `[가정]` (`tests/load/popular/popular.js` 기본값)
- `GET /api/v1/catalog/popular`는 5초마다 만든 TOP 스냅샷 **키 하나**를 모든 요청이 읽습니다. 이 키가 만료되면 요청마다 order에 상품 상태를 다시 물으러 가는 갱신이 몰릴 수 있습니다.
- **신호:** 운영에서 본 장애가 아니라 시험으로 재현한 구조적 위험입니다. 지터만 둔 캐시에 동시 요청 200개를 넣으면 갱신이 200번 일어납니다.

## 고려한 선택지 (Considered Options)

- A. TTL 지터만
- B. 락을 못 얻은 요청은 기다림
- **C. 논리 만료 + 낡은 값 + 단일 비행 + 분산 락 + 로컬 캐시**

## 결정 (Decision Outcome)

고른 선택지: "C. 논리 만료 + 낡은 값 + 단일 비행 + 분산 락 + 로컬 캐시".

| 장치 | 하는 일 | 값 (`services/catalog/app/src/main/resources/application.yml`) |
|---|---|---|
| 논리 만료 | `softTtl`이 지나면 「낡음」이지만 값은 계속 줌. `hardTtl`을 넘기거나 없으면 DB로 대신 읽지 않고 503 | soft 10초, hard 60초 |
| 단일 비행 | 갱신 요청은 서버 안에서 한 번에 하나, 시도 사이 최소 간격. 요청은 갱신을 기다리지 않음 | 간격 1초 |
| 분산 락 | 서버 사이에서 한 번만 갱신. 락을 얻은 쪽이 신선도를 다시 확인하고, 저장은 락 토큰이 내 것일 때만 | 락 TTL 15초 |
| 로컬 캐시 | 서버마다 스냅샷을 짧게 들고 있어 Redis 읽기를 줄임 | 2초 |

- **이유:** 지터는 「언제」를 흩지만 「몇 번」은 줄이지 못합니다. 갱신이 필요한 순간에도 낡은 값을 주면서 갱신은 한 곳에서 한 번만 하게 해서, 신선도를 조금 내주고 갱신 폭주를 막습니다.

### 확인 방법 (Confirmation)

- 원천: `services/catalog/app/src/test/kotlin/com/commerce/catalog/ranking/application/PopularSnapshotHotKeyIT.kt` (시험 7개)

order는 스텁이고 Redis는 컨테이너입니다. 시계는 시험용 시계를 앞으로 돌립니다.

| 값 | 조건 | 시험 |
|---|---|---|
| 갱신 **200번** | 지터만 둔 비교용 캐시, **빈 상태**, 동시 요청 200개. 비교용 로더는 200개가 모두 도착할 때까지 기다려 일부러 전부 겹치게 함. 지터 0초·5초 둘 다 같음 | `지터만 넣은 캐시는 키 하나가 만료되면 요청 수만큼 갱신하고 우리 구성은 한 번만 갱신한다` |
| 갱신 **1번** | 우리 구성, **논리 만료 직후(낡은 값이 있음)**, 갱신을 붙잡아 둔 채 동시 요청 200개. 응답은 모두 낡은 값 | `스냅샷이 논리 만료된 순간 동시 요청 200개가 몰려도 갱신은 한 번만 일어난다` (위 시험도 같은 값을 확인) |

그 밖의 시험:

| 확인하는 것 | 시험 이름 |
|---|---|
| 서버 둘: 락을 쥔 동안 다른 서버는 갱신 안 함, 끝나면 신선도 재확인 | `서버가 둘이어도 분산 락 덕에 갱신은 한 번만 일어나고 락을 얻은 쪽이 신선도를 다시 확인한다` |
| 갱신이 느려도 요청은 기다리지 않음, 서빙 상한을 넘으면 낡은 값도 안 줌 | `갱신이 느리면 요청은 기다리지 않고 낡은 값을 받고 서빙 상한을 넘으면 낡은 값을 주지 않는다` |
| 락을 쥔 프로세스가 죽음 → 락이 TTL로 풀려 한 번 갱신 | `락을 쥔 프로세스가 죽으면 락이 TTL로 풀려 다른 요청이 한 번 갱신한다` |
| 락이 만료될 만큼 느린 갱신이 새 소유자의 락·스냅샷을 못 건드림 | `락이 만료될 만큼 느린 갱신은 늦게 끝나도 새 소유자의 락과 스냅샷을 건드리지 못한다` |
| 로컬 캐시: Redis `HGETALL` 횟수 ≤ 경과 시간 ÷ 로컬 TTL + 2 (시험에서는 로컬 TTL 100ms) | `로컬 캐시는 요청이 몰려도 Redis 스냅샷 읽기를 로컬 TTL당 한 번 안팎으로 줄인다` |

## 선택지별 장단점 (Pros and Cons of the Options)

### A. TTL 지터만

- 좋음: 여러 키가 동시에 만료되는 것은 흩음
- 나쁨: 키 하나의 만료는 못 막음
- 근거: 시험으로 재현: 지터 0초·5초 모두 갱신 200번

### B. 락을 못 얻은 요청은 기다림

- 좋음: 갱신은 1번 `[판단]`
- 나쁨: 요청이 갱신 시간만큼 기다림 `[판단]`
- 근거: 구현·측정하지 않음

### C. 논리 만료 + 낡은 값 + 단일 비행 + 분산 락 + 로컬 캐시

- 판단: 채택
- 근거: 위 「확인 방법」

## 한계와 더 볼 것 (More Information)

- **200과 1은 서로 비교하는 값이 아닙니다.** 200은 비교용 캐시가 빈 상태에서 로더를 겹치게 만든 **최악 조건**이고, 1은 낡은 값이 있는 상태의 값입니다. 보이는 것은 「중복 갱신이 구조상 가능한가」이지 「얼마나 자주 일어나는가」가 아닙니다.
- 갱신 대상이 order 스텁이라 실제 order와 네트워크 지연은 없습니다.
- 낡은 값을 최대 `hardTtl`(60초)까지 줍니다. 락을 쥔 프로세스가 죽으면 락 TTL 동안(15초) 갱신이 멈춰 낡은 값이 소프트 10초 + 15초 ≈ 25초 + 갱신 1회까지 갈 수 있습니다 `[계산]`.
- 갱신이 락 TTL보다 오래 걸리면 두 번째 갱신이 시작될 수 있습니다. 낭비일 뿐이고 락 토큰 확인과 `builtAt` 비교로 옛 값이 새 값을 덮지는 않습니다(위 시험).
- 읽기 지연(p99)과 Redis 읽기 횟수의 k6 결과는 싣지 않았습니다. 재는 스크립트(`tests/load/popular/popular.js`, `tests/load/popular/popular-snapshot.sh`)만 저장소에 있고 결과 파일은 없습니다.
- 키 하나를 읽는 Redis 자체의 처리 한계(`HGETALL` 한 번에 스냅샷 전체)는 시험하지 않았습니다.

코드 위치:

| 역할 | 위치 |
|---|---|
| 읽기와 낡음 판정 | `services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/GetPopularProductsService.kt` |
| 단일 비행·락·갱신 | `services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/PopularSnapshotRefreshHandler.kt` |
| 분산 락 | `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/RedisRankingLock.kt` |
| 락 토큰 확인 저장 | `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/RedisPopularSnapshotRepository.kt` |
| 로컬 캐시 | `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/cache/LocalCachedPopularSnapshotAdapter.kt` |
