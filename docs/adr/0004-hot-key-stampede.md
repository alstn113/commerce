---
status: accepted
date: 2026-11-28
---

# 0004. 인기 순위 키 하나가 만료될 때 갱신이 한꺼번에 몰리지 않게 한다

> **결론:** 갱신을 요청이 하지 않게 합니다. 스냅샷은 worker의 5초 스케줄러만 만들되(worker가 여럿이어도 짧은 임대로 주기당 한 곳) api는 읽기만 하므로, 키가 낡은 순간 요청이 얼마나 몰려도 order 호출은 0번입니다(시험: 동시 200개). 낡은 값은 `hardTtl`(60초)까지 주고 그 뒤는 503입니다. 처음(2026-11-28)에는 요청이 갱신을 맡는 「논리 만료 + 단일 비행 + 분산 락」(선택지 C)으로 막았지만(같은 규모 동시 200개에서 갱신 1번), 5초 스케줄러가 같은 일을 이미 하고 있어 2026-11-30에 C를 걷고 D로 바꿨습니다.

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계: 쓰기 단계(0~3)와 별개의 읽기 핫 키. 인기 조회 피크 초당 1,000회 `[가정]` (`tests/load/popular/popular.js` 기본값)
- `GET /api/v1/catalog/popular`는 5초마다 만든 TOP 스냅샷 **키 하나**를 모든 요청이 읽습니다. 이 키가 만료되는 순간 요청마다 order에 상품 상태를 다시 물으러 가는 갱신이 몰릴 수 있습니다.
- **신호:** 운영에서 본 장애가 아니라 시험으로 재현한 구조적 위험입니다. 요청 시점에 갱신하는 캐시를 지터만 두고 빈 상태에서 동시 요청 200개를 넣으면 갱신이 200번 일어났습니다(선택지 A의 근거, 비교용 시험은 C를 걷으며 같이 지움).

## 고려한 선택지 (Considered Options)

- A. TTL 지터만
- B. 락을 못 얻은 요청은 기다림
- C. 논리 만료 + 낡은 값 + 단일 비행 + 분산 락 + 로컬 캐시 (요청이 낡은 값을 보면 갱신을 부름) **— 2026-11-30 폐기**
- **D. 스케줄러 전용 갱신 + 낡은 값 + 로컬 캐시**

## 결정 (Decision Outcome)

고른 선택지: "D. 스케줄러 전용 갱신 + 낡은 값 + 로컬 캐시".

| 장치 | 하는 일 | 값 (`services/catalog/app/src/main/resources/application.yml`) |
|---|---|---|
| 스케줄러 갱신 | worker의 `RefreshPopularSnapshotScheduler`만 스냅샷을 만들어 저장. 요청은 갱신을 부르지 않음 | 5초 |
| 논리 만료 | `softTtl`이 지나면 「낡음」(`stale=true`)이지만 값은 계속 줌. `hardTtl`을 넘기거나 없으면 DB로 대신 읽지 않고 503 | soft 10초, hard 60초 |
| 로컬 캐시 | 서버마다 스냅샷을 짧게 들고 있어 Redis 읽기를 줄임 | 2초 |
| 갱신 임대 | 스케줄러 갱신에만 ShedLock 임대(랭킹 Valkey, 키 `job-lock:catalog:catalog-job:popular-snapshot`)를 둬 worker가 몇 대여도 주기당 한 곳만 24개 버킷 `ZUNIONSTORE`와 order 상품 조회를 함. 요청 경로에는 락이 없음. 임대가 만료·유실돼 겹쳐도 저장은 Lua 한 번에 키를 통째로 바꾸고 더 새 `builtAt`이 이미 있으면 거절(`NEWER_EXISTS`)해 결과가 같음(마지막 방어선) | `snapshot-lock-min` 4초(주기보다 조금 짧게), `lockAtMostFor` 10초 |

- **이유:** 핫 키가 만료될 때 몰리는 것은 「읽는 쪽이 갱신을 맡기 때문」이라, 갱신을 읽는 쪽에서 빼면 몇 번 일어날지를 따질 필요가 없어집니다. 실무에서도 인기 TOP N은 한 곳이 미리 계산해 두고 API는 읽기만 하는 모양이 일반적입니다 `[판단]`(링크 없음).
- **C를 폐기한 이유:** 5초 스케줄러가 이미 `softTtl`(10초) 안에 스냅샷을 다시 쓰므로, 요청 시점 갱신이 더한 일은 「worker가 죽었을 때 api가 대신 살려 주는」 것뿐이었습니다. 그 대가가 핸들러 하나, 분산 락(갱신용), 시간 설정 둘(`refresh-lock-ttl`, `refresh-attempt-gap`), 시험 여러 개였습니다. worker가 멈추면 `ranking-fresh` SLO(스냅샷 나이 30초 이하인 분, `infra/monitoring/README.md`)와 `hardTtl` 503이 이미 신호를 줍니다.

### 결과 (Consequences)

- 좋음: 읽기 경로에 order 호출·락·백그라운드 스레드가 없습니다. 갱신 코드는 스케줄러가 부르는 서비스 하나(`RefreshPopularSnapshotService`)입니다.
- 나쁨: api가 worker를 대신하지 않습니다. worker 없이 api만 뜬 구성에서는 스냅샷이 만들어지지 않아 503이고, worker가 멈추면 마지막 스냅샷을 최대 `hardTtl`(60초)까지 낡은 채로 주다가 503이 됩니다. 이 구간은 `ranking-fresh`가 나쁜 분으로 셉니다.
- 갱신 임대 때문에 worker 수와 무관하게 갱신 비용(Valkey 합집합·order 조회)이 주기당 한 번입니다. 대가는 임대 키 하나와 임대를 쥔 worker가 죽으면 최대 `lockAtMostFor`(10초) 동안 갱신이 비는 것인데 `softTtl` 10초·`hardTtl` 60초 안입니다 `[계산]`. 랭킹 Valkey가 끊기면 임대를 못 얻어 갱신이 멈추지만 갱신도 같은 Valkey에 쓰므로 새 실패 모드는 아닙니다(스케줄러가 오류를 로그로 남김).

### 확인 방법 (Confirmation)

order는 스텁이고 Redis는 컨테이너입니다. 시계는 시험용 시계를 앞으로 돌립니다.

| 확인하는 것 | 시험 |
|---|---|
| 논리 만료 뒤 동시 요청 200개: 모두 낡은 값(`stale=true`)을 받고 order 호출 0번 | `PopularSnapshotHotKeyIT`: `스냅샷이 논리 만료된 뒤 동시 요청 200개가 몰려도 요청은 order를 부르지 않고 낡은 값을 받는다` |
| 서빙 상한을 넘으면 동시 요청 200개 모두 거절되고 order 호출 0번, 정기 갱신(서비스 호출)이 되살림 | `PopularSnapshotHotKeyIT`: `서빙 상한을 넘으면 요청이 몰려도 …` |
| worker 둘이 겹쳐 갱신해도 스냅샷이 온전하고, 옛 시각의 갱신이 더 새 스냅샷을 못 덮음(`NEWER_EXISTS`) | `PopularSnapshotHotKeyIT`: `worker가 겹쳐 갱신해도 …` |
| worker 둘(앱 둘)이 정기 갱신을 동시에 돌려도 임대 시간 안에는 `ZUNIONSTORE`가 한 번 이하(임대를 0초로 바꾸면 이 시험이 실패함을 확인) | `RankingSchedulerIT`: `worker 둘이 정기 갱신을 동시에 돌려도 …` |
| 로컬 캐시: Redis `HGETALL` 횟수 ≤ 경과 시간 ÷ 로컬 TTL + 2 (시험에서는 로컬 TTL 100ms) | `PopularSnapshotHotKeyIT`: `로컬 캐시는 요청이 몰려도 …` |
| Redis가 끊겨도 서빙 상한까지 마지막 정상 값을 주고 그 뒤는 거절 | `PopularSnapshotRedisOutageIT` |
| 낡음·서빙 상한·없음 판정(갱신 호출 없음), 갱신 결과 분기 | `GetPopularProductsServiceTest`, `RefreshPopularSnapshotServiceTest` |
| worker의 정기 갱신이 재구축이 오래 걸려도 계속됨, 실제 프로세스에서 결제·취소가 인기 순서에 반영됨(스케줄러 5초 주기만으로 시험 제한 60초 안) | `RankingSchedulerIT`, `CatalogRankingEndToEndTest` |

## 선택지별 장단점 (Pros and Cons of the Options)

### A. TTL 지터만

- 좋음: 여러 키가 동시에 만료되는 것은 흩음
- 나쁨: 키 하나의 만료는 못 막음
- 근거: 요청 시점 갱신 캐시에서 지터 0초·5초 모두 갱신 200번(빈 상태, 비교용 로더는 200개가 모두 도착할 때까지 기다려 일부러 전부 겹치게 함). 2026-11-30에 비교용 시험을 지워 지금은 재현하지 않음 `[이전 측정]`

### B. 락을 못 얻은 요청은 기다림

- 좋음: 갱신은 1번 `[판단]`
- 나쁨: 요청이 갱신 시간만큼 기다림 `[판단]`
- 근거: 구현·측정하지 않음

### C. 논리 만료 + 낡은 값 + 단일 비행 + 분산 락 + 로컬 캐시 (폐기)

- 좋음: 낡은 값을 주면서 갱신은 서버 안에서 하나, 서버 사이에서 한 번만. 같은 규모 동시 200개에서 갱신 1번(낡은 값이 있는 상태, 갱신을 붙잡아 둔 채) `[이전 측정]`. worker가 죽어도 api가 스냅샷을 살림
- 나쁨: 스케줄러와 같은 일을 두 곳이 함. 핸들러·락·시간 설정·시험이 늘어남. 락 TTL(15초)보다 오래 걸리는 갱신은 두 번째 갱신을 시작할 수 있었고, 락을 쥔 프로세스가 죽으면 낡은 값이 소프트 10초 + 락 15초 ≈ 25초 + 갱신 1회까지 갔음 `[계산]`
- 판단: 폐기. 이유는 위 「결정」

### D. 스케줄러 전용 갱신 + 낡은 값 + 로컬 캐시

- 판단: 채택
- 근거: 위 「확인 방법」

## 한계와 더 볼 것 (More Information)

- 갱신 대상이 order 스텁이라 실제 order와 네트워크 지연은 없습니다.
- worker 시계가 서로 어긋나면 시계가 늦은 worker의 저장이 그 차이만큼 `NEWER_EXISTS`로 거절됩니다. 값은 온전하고 갱신 간격만 거칠어집니다 `[판단]`.
- 모든 worker가 멈추면 갱신이 멈춥니다. api가 대신 살려 주지 않고 `ranking-fresh`와 `hardTtl` 503이 알립니다. 임대를 쥔 worker 하나가 죽으면 다른 worker가 임대 만료(최대 10초) 뒤 이어받습니다.
- 읽기 지연(p99)과 Redis 읽기 횟수의 k6 결과는 싣지 않았습니다. 재는 스크립트(`tests/load/popular/popular.js`, `tests/load/popular/popular-snapshot.sh`)만 저장소에 있고 결과 파일은 없습니다.
- 키 하나를 읽는 Redis 자체의 처리 한계(`HGETALL` 한 번에 스냅샷 전체)는 시험하지 않았습니다.
- 2026-11-30 변경: 요청 시점 갱신(C)과 그 분산 락을 걷었습니다. 같은 날 worker를 상시 둘 이상 두는 배포를 전제로, 스케줄러 갱신에만 ShedLock 임대를 다시 두었습니다(요청 경로는 그대로 락 없음). 재구축용 락(`RedisRankingLock`, `REBUILD`)은 그대로입니다. 재구축 Lua(`begin`·`publish`)가 락 키의 토큰을 직접 검사하는 펜싱이라 토큰을 밖으로 내주지 않는 ShedLock으로 바꿀 수 없습니다.

코드 위치:

| 역할 | 위치 |
|---|---|
| 읽기와 낡음 판정 | `services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/GetPopularProductsService.kt` |
| 스케줄러 갱신과 임대 | `services/catalog/core/src/main/kotlin/com/commerce/catalog/ranking/application/RefreshPopularSnapshotService.kt`, `services/catalog/app/src/main/kotlin/com/commerce/catalog/ranking/presentation/scheduler/RefreshPopularSnapshotScheduler.kt`(`@SchedulerLock`), `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/config/SnapshotLockConfig.kt`(Redis 공급자) |
| 더 새 스냅샷만 남기는 저장 | `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/redis/RedisPopularSnapshotRepository.kt`, `services/catalog/infra/src/main/resources/lua/catalog/ranking/save-snapshot.lua` |
| 로컬 캐시 | `services/catalog/infra/src/main/kotlin/com/commerce/catalog/ranking/infra/cache/LocalCachedPopularSnapshotAdapter.kt` |
