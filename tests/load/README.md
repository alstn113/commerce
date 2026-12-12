# 결제 흐름 부하 측정 (k6)

> **노트북에서 잰 값이고 운영 처리량이 아닙니다.** k6, 앱 두 개, MySQL이 CPU를 나눠 씁니다. 숫자는 "어디가 먼저 막히나"를 가리는 데만 씁니다.
> **가짜 토스 승인 지연 300ms는 가정한 값입니다.** 토스 문서에 지연 값은 없습니다.

## 파일 지도

모든 명령은 저장소 루트에서 실행합니다. 공통으로 Docker, k6, JDK 25(macOS `/usr/libexec/java_home -v 25`), python3가 필요합니다. 아래 「결과를 쓰는 곳」이 「아직 없음」이면 스크립트만 있고 결과는 저장소 어디에도 없습니다.

### `checkout/` 결제 흐름 (쿠폰 발급 → 장바구니 → 주문서 → 결제하기(주문 + 쿠폰 예약) → 승인)

전제: `run.sh up`이 MySQL(3307)·Kafka(9092)와 order(18080)·coupon(18081)·notification(18082)·user(18083)를 띄우고 관리자 계정을 만듭니다(끝나면 `down`). 앱은 `./gradlew -q bootJar`로 먼저 빌드합니다.

| 파일 | 무엇을 재나 | 실행 예 | 결과를 쓰는 곳 |
|---|---|---|---|
| `run.sh` | 결제 한 바퀴를 초당 N회 30초 돌려 단계별(주문·예약·승인) p99와 정합성(재고·쿠폰·outbox)을 봅니다 | `tests/load/checkout/run.sh up` 뒤 `tests/load/checkout/run.sh k6 200 0` | 이 README 「결과」·「읽은 것」(`docs/adr/0001`·`0005`가 원천으로 인용) |
| `flow.js` | `run.sh`·`ab.sh`·`checks/`가 부르는 k6 시나리오(직접 실행하지 않음) | `run.sh k6 ...`가 부름 | 위와 같음 |
| `ab.sh` | 전환 전(A)·뒤(B) jar를 A1·B1·A2·B2로 번갈아 초당 200회 30초(판마다 DB를 새로 만듦). A 쪽은 옛 구조의 `load-test/flow.js`를 그대로 씁니다 | `tests/load/checkout/ab.sh` (A는 옛 커밋 worktree가 먼저 필요, 만드는 명령은 파일 안 `A 준비:` 주석) | 이 README 「결과」의 「전환 전(A)·뒤(B) 번갈아 비교」 |

### `checks/` 가벼운 확인 여섯 가지 (옛 `e-checks/`, E1~E6)

전제: 앱 jar를 `SRC` worktree에서 미리 빌드해 둡니다(`lib.sh` 머리 주석의 `git worktree add --detach $SRC <커밋>` 뒤 `./gradlew bootJar`, 기본 `SRC`는 `$TMPDIR/commerce-load-checks-src`). 판마다 컨테이너 `load-checks-mysql`·`load-checks-kafka`·`load-checks-redis`를 새로 띄우고 3307·9092·6379를 쓰므로 `checkout/run.sh up`과 동시에 돌리지 않습니다. 원자료는 `tests/load/out/checks/<태그>/`에 쌓입니다.

| 파일 | 무엇을 재나 | 실행 예 | 결과를 쓰는 곳 |
|---|---|---|---|
| `flow-rounds.sh` (옛 E1·E2) | `flow.js`를 한 판 돌리며 연결 풀·스레드·CPU를 1초마다 기록해, 풀 크기 같은 설정을 바꿔 비교합니다 | `tests/load/checks/flow-rounds.sh pool10-rate400 400 0 --spring.datasource.hikari.maximum-pool-size=10` | 아직 없음(`docs/adr/0001`이 스크립트만 가리킴) |
| `hot-product-lock.sh` (옛 E3) | 상품 하나에 몰릴 때 상품 행 잠금 보유 시간을 MySQL `performance_schema`로 잽니다 | `tests/load/checks/hot-product-lock.sh` | 아직 없음(이 README 「다음에 바꿀 것」의 「잠금 시간 실측」이 기다림) |
| `first-come-coupon.sh`, `first-come-coupon.js`, `first-come-coupon-summary.py` (옛 E4) | 선착순 쿠폰 응모를 초당 500회 20초 보내 소비자의 발급 속도 상한을 잽니다 | `tests/load/checks/first-come-coupon.sh` | [ADR 0003](../../docs/adr/0003-first-come-coupon-loss.md)(별도 묶음 발급 비교) |
| `old-claim-query.sh` (옛 E5) | outbox 집기 쿼리의 옛 모양·새 모양을 쌓인 행 1만·10만 뒤에서 `EXPLAIN ANALYZE`로 비교합니다(MySQL만 씀) | `tests/load/checks/old-claim-query.sh` | `docs/adr/0005`(결과 없음) |
| `reconcile-unknown.sh`, `reconcile-unknown.js`, `reconcile-unknown-summary.py` (옛 E6) | 주문 서버만 재시작한 뒤 PAYING·UNKNOWN 합계가 0이 될 때까지 관측합니다. 두 대기 시간은 시험용 5초이며 모의 PG 장부를 유지합니다 | `tests/load/checks/reconcile-unknown.sh reconcile-unknown 200` | `docs/adr/0002`(결과 없음) |
| `lib.sh`, `summarize.py` | 공용: 컨테이너·앱 기동과 정리, 1초 표본 수집(`lib.sh`), 표본에서 부하 구간 평균·흐름당 증분 계산(`summarize.py`) | 각 스크립트가 부름(직접 실행하지 않음) | – |

### `search/` 상품 검색 (OpenSearch와 DB 기준선)

전제: `checkout/run.sh up`의 MySQL 컨테이너(`commerce-k6-mysql`)에 `seed-products.sql`로 50만 건을 넣고, order(18080)·OpenSearch(nori 이미지)·Kafka·catalog(8084)를 띄운 뒤 catalog 전체 재색인을 끝냅니다(띄우는 방법은 `search.js` 머리 주석). `search.js`의 order 기본 주소는 8080이라 `run.sh up`의 order를 쓰려면 `-e ORDER=http://localhost:18080`을 줍니다.

| 파일 | 무엇을 재나 | 실행 예 | 결과를 쓰는 곳 |
|---|---|---|---|
| `seed-products.sql` | (준비물) 상품 50만 건과 SKU 시드. 건수는 `@seed_rows`로 줄입니다 | `docker exec -i commerce-k6-mysql mysql -uroot -proot order_db < tests/load/search/seed-products.sql` | – |
| `search.js` | catalog 검색과 DB 폴백(FULLTEXT)을 같은 낱말·도착률로 잽니다. LIKE와의 비교는 order 내부 API에서 뺐고 `db-baseline.sql`·`db-parallel.sh`가 같은 질의를 DB에서 직접 잽니다 | `k6 run -e TARGET=catalog -e CLASS=common -e RATE=100 tests/load/search/search.js` | 아직 없음(이 README에 검색 결과 절이 없음) |
| `opensearch-direct.js` | catalog와 같은 질의를 OpenSearch에 직접 보내 서버 `took`과 왕복 시간을 잽니다 | `k6 run -e OPENSEARCH=http://localhost:9210 -e CLASS=common tests/load/search/opensearch-direct.js` | 아직 없음 |
| `db-baseline.sql` | 검색 쿼리를 MySQL 안에서 반복 실행한 시간(네트워크·앱 제외) | `docker exec -i commerce-k6-mysql mysql -uroot -proot --default-character-set=utf8mb4 order_db < tests/load/search/db-baseline.sql` | 아직 없음 |
| `db-parallel.sh` | 같은 DB 질의를 여러 세션에서 동시에 돌려 병렬로 늘어나는지(서로 기다리는지) 봅니다 | `tests/load/search/db-parallel.sh commerce-k6-mysql fulltext 4` | 아직 없음 |
| `index-lag.sh` | 상품 변경 사건을 Kafka로 쏜 뒤 색인까지의 지연(`indexedAt - occurredAt`)을 잽니다 | `tests/load/search/index-lag.sh KAFKA_CONTAINER commerce-k6-mysql http://localhost:9200 500 30` | 아직 없음 |

### `popular/` 인기 상품 조회

전제: catalog(8084), 랭킹 전용 Redis(6380)·Kafka·order가 떠 있고 첫 재구축으로 스냅샷이 만들어져 있어야 합니다(`popular.js` 머리 주석).

| 파일 | 무엇을 재나 | 실행 예 | 결과를 쓰는 곳 |
|---|---|---|---|
| `popular.js` | `GET /api/v1/catalog/popular`를 초당 1,000회 30초 읽어 p99(합격선 50ms)와 오류율을 잽니다 | `k6 run -e CATALOG=http://localhost:8084 tests/load/popular/popular.js` | `docs/adr/0004`(결과 없음) |
| `popular-snapshot.sh` | (준비물) 측정용 스냅샷을 랭킹 Redis에 직접 써서 신선·만료 경계를 만듭니다 | `tests/load/popular/popular-snapshot.sh RANKING_REDIS_CONTAINER commerce-k6-mysql 0` | `docs/adr/0004` |

### `display/` 전시 조회 (M1~M6)

전제: 먼저 `tests/load/checkout/run.sh up`, 그리고 `jq`. `display.sh up`이 display 전용 MySQL(3308)·Redis(16381)와 display 두 대(8085·8185)를 띄웁니다(끝나면 `down`).

| 파일 | 무엇을 재나 | 실행 예 | 결과를 쓰는 곳 |
|---|---|---|---|
| `display.sh` | M1~M6: 단계·행사 도착률, 콜드 복구, 반영 지연, 장애 주입(Redis·order·DB), 주문 흐름과 자원 공유 | `tests/load/display/display.sh up`, `seed`, `m1` 순서로 | 이 README 「전시(display) 측정 M1~M6」 |
| `display.js` | 전시 조회를 초당 N회 읽는 k6 시나리오(`display.sh`가 부름) | `k6 run -e RATE=500 -e DUR=60s -e PATTERN=uniform tests/load/display/display.js` | 위와 같음 |
| `display-lag.js` | M4: 편집·철회가 두 display 인스턴스에 보일 때까지의 시간 | `tests/load/display/display.sh m4`가 부름 | 위와 같음 |
| `display-probe.py` | M5: 한 지면을 1초마다 읽어 상태 전이(카드 나이, 503 시점)를 출력합니다 | `python3 tests/load/display/display-probe.py http://localhost:8085 1 60` | 위와 같음 |
| `display-report.py` | k6 요약 JSON을 한 줄로 줄입니다(`display.sh`가 `out/display-results.txt`에 덧붙임) | `display.sh`가 부름 | 위와 같음 |

결과 원자료는 `tests/load/out/`에 쌓이고 git에 들어가지 않습니다(`.gitignore`). 이 README의 표는 그중 남길 값만 옮긴 것입니다.

## 환경 (2026-11-26)

| 항목 | 값 |
|---|---|
| 기계 | Apple M5 Pro, 15코어 |
| DB | Docker `mysql:8.4`, max_connections 500, 두 서비스가 같은 컨테이너의 DB 둘을 씀 |
| 앱 | JDK 17, `-Xmx512m`, Tomcat 스레드 200(기본), Hikari 최대 10(측정 시점 기본값, 서비스마다. 이후 order만 20으로 올려 현재 order의 `application.yml`은 20) |
| 쿠폰 HTTP | 연결 1초, 읽기 3초 타임아웃 |
| k6 | v2.3.0, `constant-arrival-rate` 30초, maxVUs 2,000 |

## 실행

```bash
tests/load/checkout/run.sh up       # MySQL·Kafka + 앱 네 개(local 프로필: dev 엔드포인트, JWT 서명 키 생성, 내부 토큰), 관리자 계정을 DB에서 만듦
tests/load/checkout/run.sh smoke    # 정상 결제 1회만. k6 명령도 측정 전에 이것부터 돌리고 실패하면 멈춤
tests/load/checkout/run.sh k6 200 0 # 초당 200회 흐름, 상품 20개에 분산
tests/load/checkout/run.sh k6 400 1 # 초당 400회, 상품 하나에 집중(선착순 핫로우)
RELAY_WORKERS=4 tests/load/checkout/run.sh restart
tests/load/checkout/run.sh down
```

이전 Flyway 이력이 있으면 폐기 가능한 부하 실험 전용 DB에 한해 `tests/load/checkout/run.sh down` 후 `tests/load/checkout/run.sh up`으로 초기화합니다.

한 회 = (VU마다 처음 한 번 가입·로그인) 쿠폰 발급 → 장바구니 → 주문서 만들기(`POST /api/v1/checkouts`) → 쿠폰 고르기(`PUT …/coupon`) → 결제하기(`POST …/orders`: 주문 + 쿠폰 예약 + 결제 준비) → 결제창 인증(가짜) → `confirm`(승인). 회마다 HTTP를 7번 호출합니다. 단계 지표는 `step_checkout`(주문서 + 쿠폰 고르기, 재고·쿠폰을 잡지 않는 읽기·계산)·`step_order`(결제하기)·`step_confirm`이고, 2026-12-01 이전 결과표의 `step_order`(주문 생성)·`step_prepare`(쿠폰 예약)는 흐름이 바뀌기 전의 단계라 새 결과와 경계가 다릅니다(결제하기 = 옛 주문 + 옛 예약).
setup()에서 관리자로 로그인해 상품·템플릿을 만듭니다. VU마다 가입·로그인한 사용자 토큰을 재사용합니다(템플릿 수 `TEMPLATES`만큼 돌면 새 사용자). 앱은 JDK 25로 실행하고 루프백(127.0.0.1)에만 바인딩합니다.
측정 뒤 `/dev/consistency`와 쿠폰 DB 집계로 정합성을 봅니다. 결과는 `tests/load/out/`(git 제외)에 남습니다.

## 결과

| 회/초(요청) | 릴레이 | 실제 회/초 | 주문 p99 | 예약 p99 | 승인 p99 | 끝난 뒤 outbox 대기 | 정합성 |
|---|---|---|---|---|---|---|---|
| 100 | 1 | 98.6 | 6ms | 13ms | 312ms | 0 | ✅ |
| 200 | 1 | 197 | 16ms | 20ms | 319ms | 1,590 (쌓이기 시작) | ✅ |
| 400 | 1 | 306 (드롭 1,618) | 1.0s | 1.07s | 1.36s | 9,284 | ✅ |
| 800 | 1 | 281 (드롭 14,353) | 1.61s | 1.89s | 1.95s | 17,237 | ✅ |
| 400, 상품 1개 | 1 | 249 (드롭 3,307) | 1.64s | 1.72s | 1.98s | 23,544 | ✅ |
| 200 | 4 | 184 (드롭 289) | 320ms | – | 2.49s | 4,525 | ✅ |
| 300 | 4 | 183 (드롭 2,644) | 4.94s | – | 5.48s | 9,866 | ✅, 예약 타임아웃 15건 → 해제 |

### 릴레이 분리 뒤 (집기 → HTTP → 기록, HTTP 동안 커넥션을 놓음)

| 회/초(요청) | 릴레이 | 실제 회/초 | 주문 p99 | 예약 p99 | 승인 p99 | 끝난 뒤 outbox 대기 | 정합성 |
|---|---|---|---|---|---|---|---|
| 200 | 1 | 197 | 26ms | 26ms | 319ms | 301 | ✅ |
| 300 | 1 | 296 | 66ms | 110ms | 403ms | 5,841 | ✅ |
| 400 | 1 | 331 (드롭 1,112) | 1.04s | 1.24s | 1.43s | 15,050 | ✅ |
| 200 | 4 | 196 | 68ms | 176ms | 400ms | 529 | ✅ |
| 300 | 4 | 294 (드롭 45) | 102ms | 189ms | 465ms | 6,504 | ✅ |
| 400 | 4 | 335 (드롭 1,066) | 700ms | 752ms | 1.04s | 15,259 | ✅ |

- 부하가 끝난 뒤 밀린 행 비우는 속도: 작업자 1개 초당 91건, 4개 초당 426건 이상(15초 안에 6,399건을 모두 비움).
- 첫 작업자 4개 측정은 측정 중 컴퓨터가 잠들어(쿠폰 서비스 로그 `clock leap 7m42s`) 버리고 다시 쟀습니다.

- **정합성:** 모든 실행에서 재고 불일치 0, `PAID`인데 승인 아님 0, 실패 outbox 0. 쿠폰 `USED` = 사용 건 `CONFIRMED`, `RESERVED` = 아직 안 나간 확정(outbox 대기)과 일치합니다(측정 시점 차이로 1건 안팎).
- **릴레이 처리량:** 밀린 outbox를 비우는 속도는 작업자 1개 초당 105건, 4개 초당 238건(배수 2.3배).

### 알림까지 넣은 뒤 (서비스 3개 + Kafka, 릴레이 작업자 4개)

| 회/초(요청) | 단계 | 실제 회/초 | 주문 p99 | 승인 p99 | 끝난 뒤 쿠폰 outbox / 사건 대기 | 알림 지연 p50 / p99 | 정합성 |
|---|---|---|---|---|---|---|---|
| 200 | 처음(사건을 한 건씩 기다리며 발행) | 196 | 78ms | 417ms | 967 / 2,351 | 17.1s / 19.7s | ✅ |
| 300 | 처음 | 269 (드롭 464) | 435ms | 814ms | 6,144 / 8,438 | 18.7s / 46.0s | ✅ |
| 400 | 처음 | 291 (드롭 1,885) | 1.26s | 1.63s | 12,100 / 15,304 | 40.3s / 68.0s | ✅ |
| 200 | 집기 쿼리 인덱스 + 묶음 발행 | 197 | 55ms | 379ms | **0 / 0** | **4.5s / 6.0s** | ✅ |
| 300 | 〃 | 287 (드롭 189) | 247ms | 622ms | 5,072 / 3,215 | 5.4s / 20.6s | ✅ |
| 400 | 〃 | 292 (드롭 1,792) | 1.26s | 1.63s | 10,540 / 7,023 | 18.4s / 38.6s | ✅ |

- 알림 지연은 이벤트 발생(`occurredAt`)부터 업체 접수 확인(현재 `provider_accepted_at`)까지로 쟀습니다. 당시 알림 서비스의 inbox 수와 발행한 이벤트 수가 같았습니다.
- 중간에 "묶음 발행"만 넣었을 때는 오히려 나빠졌습니다(200회 주문 p99 650ms). 원인은 집기 쿼리였습니다. `OR` + `ORDER BY id LIMIT`가 PK를 처음부터 훑어 **50건을 집으려고 15,049행**(발행 끝난 행 포함)을 읽고 잠갔다 풀었습니다. `(status, id)` 인덱스 + 상태별 두 쿼리로 바꾸니 50행만 읽습니다(EXPLAIN ANALYZE 3.9ms → 0.21ms). 같은 모양인 쿠폰 outbox·알림 발송 쿼리도 함께 고쳤습니다.

### 헥사고날·멀티모듈 전환 뒤 (같은 조건, 측정마다 시작 부하 기록)

| 회/초 | 측정 | 시작 부하(1분) | 실제 회/초 | 주문 p99 | 승인 p99 | 끝난 뒤 쿠폰 확정 / 사건 대기 | 알림 지연 p50 | 정합성 |
|---|---|---|---|---|---|---|---|---|
| 200 | v5 전환 전 | 기록 안 함 | 197 | 55ms | 379ms | 0 / 0 | 4.5s | ✅ |
| 200 | v7 전환 뒤 | 3.4 | 196 | 107ms | 500ms | 1,908 / 0 | 5.0s | ✅ |
| 200 | v8 전환 뒤, 다른 빌드 동시 실행 | 9.7 | 186 | 352ms | 813ms | 2,840 / 3,500 | 24.3s | ✅ |
| 300 | v5 전환 전 | 기록 안 함 | 287 | 247ms | 622ms | 5,072 / 3,215 | 5.4s | ✅ |
| 300 | v7 전환 뒤 | 7.7 | 265 | 643ms | 1.07s | 9,293 / 4,965 | 5.6s | ✅ |

**전환 전(A)·뒤(B) 번갈아 비교** (`tests/load/checkout/ab.sh`, 초당 200회 30초, 판마다 DB 새로 만듦, 같은 시간대)

| 판 | 코드 | 시작 부하 | 실제 회/초 | 주문 p99 | 승인 p99 | 끝난 뒤 확정 대기 | 정합성 |
|---|---|---|---|---|---|---|---|
| A1 | 전환 전 | 6.6 | 192 | 248ms | 693ms | 0 | ✅ |
| B1 | 전환 뒤 | 9.8 | 165 | 954ms | 1.42s | 3,877 | ✅ |
| A2 | 전환 전 | 8.9 | 176 | 644ms | 1.14s | 2,838 | ✅ |
| B2 | 전환 뒤 | 9.2 | 195 | 138ms | 543ms | 0 | ✅ |

- **결론: 전환이 느리게 만들었다는 증거는 없습니다.** 같은 코드끼리도 주문 p99가 2.6~6.9배 흔들리고 어느 쪽도 꾸준히 나쁘지 않습니다(가장 좋은 판은 전환 뒤).
- **로컬 측정은 여기까지가 적절합니다.** 병목 위치, 큰 차이(4.94초 → 102ms, 17초 → 4.5초), 부하 중 정합성은 말할 수 있지만, 수십 % 차이나 절대 처리량은 전용 장비 없이 말하지 않습니다.

- **(이전) 판단 보류:** 같은 코드(v7·v8)가 기계 부하에 따라 두세 배 흔들립니다. 이 노트북은 다른 실습(빌드·jest·다른 부하 측정)과 CPU를 나눠 써서, 전환 전후 차이(v5 대 v7)가 코드 때문인지 가를 수 없습니다.
- 가를 방법: 전환 전 jar와 뒤 jar를 같은 시간대에 번갈아(A·B·A·B) 돌려 비교합니다. 노이즈가 양쪽에 고르게 들어갑니다.
- 정합성은 모든 실행에서 위반 0입니다.

### 코드 점검 반영 전(A, `21f72e6`)·뒤(B, `0a4b638`) 번갈아 비교 (2026-11-26)

판마다 DB를 새로 만들고 앱 3개를 다시 띄움, 릴레이 작업자 4, 30초. `h` = 인기 상품 하나에 몰림. B는 연결 풀 20·스케줄러 8·사용자 헤더·한 대만 도는 배치가 들어간 코드입니다.

| 판 | 시작 부하 | 실제 회/초 | 주문 p99 | 승인 p99 | 실패 | 끝난 뒤 쿠폰 확정 대기 | 정합성 |
|---|---|---|---|---|---|---|---|
| A1-200 | 4.3 | 196 | 64ms | 412ms | 0 | 0 | ✅ |
| B1-200 | 8.2 | 196 | 170ms | 485ms | 0 | 0 | ✅ |
| A2-200 | 9.4 | 195 | 53ms | 393ms | 0 | 0 | ✅ |
| B2-200 | 8.4 | 196 | 117ms | 398ms | 0 | 1,870 | ✅ |
| A1-300 | 9.0 | 223 | 1.36s | 1.76s | 0 | 3,292 | ✅ |
| B1-300 | 11.4 | 125 | 3.49s | 3.76s | 84 | 2,941 | ✅ (예약 3초 초과 84건 → 결제 멈추고 해제) |
| A2-300 | 9.1 | 205 | 1.66s | 2.05s | 0 | 5,839 | ✅ |
| B2-300 | 7.4 | **275** | 517ms | 899ms | 0 | 6,891 | ✅ |
| A1-300h | 9.3 | 153 | 2.46s | 2.90s | 0 | 4,321 | ✅ |
| B1-300h | 7.6 | 161 | 2.49s | 2.84s | 0 | 1,786 | ✅ |

- **결론: 이번 점검이 처리량을 떨어뜨렸다는 증거는 없습니다.** 초당 200회는 양쪽 모두 요청을 다 처리했고(196회/초), 300회는 같은 B끼리도 125~275회로 흔들립니다. 실패 84건이 난 B1-300은 시작 부하가 가장 높았던 판입니다.
- **초당 200회 주문 p99는 B가 두 판 모두 두세 배 높았습니다(53~64ms → 117~170ms).** 시작 부하가 B 쪽이 높았던 탓인지, 재주문 때 상품 행을 한 번에 잠그는 쿼리(`lockAll`)·장바구니 헤더 처리 때문인지는 이 측정으로 가를 수 없습니다. 둘 다 200ms 안입니다.
- **인기 상품 하나에 몰리면 상한은 그대로 약 160회/초입니다.** 상품 행 하나에 조건부 UPDATE가 줄을 서는 구조라 이번 점검과 무관합니다. 이 상한을 올리는 후보는 재고 행 나누기·입장 제한입니다(Redis 선차감은 아래 측정에서 효과를 판정하지 못했음).
- 알림 수가 결제 수와 안 맞는 판(B1-200 9,905 등)은 Kafka를 판 사이에 비우지 않아 앞 판의 남은 사건을 다음 판의 알림 서비스가 받은 것입니다. inbox PK로 중복은 0입니다.

### 상품 행 잠금 구간 줄이기 전(A)·뒤(B) (2026-11-26, 인기 상품 하나, 번갈아 6판)

주문 행 쓰기를 잠금 앞으로 옮기고 잠그기 전에 품절을 걸렀습니다.

| 판 | 시작 부하 | 실제 회/초 | 주문 p99 | 실패 | 정합성 |
|---|---|---|---|---|---|
| A1-400h | 6.2 | 188 | 2.39s | 0 | ✅ |
| B1-400h | 8.5 | 147 | 3.68s | 37(쿠폰 예약 3초 초과 → 해제) | ✅ |
| A2-400h | 11.2 | 188 | 2.39s | 0 | ✅ |
| B2-400h | 12.0 | 231 | 1.85s | 0 | ✅ |
| A3-300h | 8.5 | 183 | 2.30s | 0 | ✅ |
| B3-300h | 11.1 | 212 | 1.43s | 0 | ✅ |

- 두 판은 16~23% 나아졌고 한 판은 나빠졌습니다. 노트북 잡음 범위라 "나빠지지 않았고 조금 나아졌을 수 있다"까지만 말할 수 있습니다. 상한을 크게 올리는 것은 잠금 줄 자체를 나누는 3단계(재고 행 나누기·입장 제한)이고, Redis 게이트는 아래 측정에서 효과를 판정하지 못해 뺐습니다(트래픽 단계 로드맵 기준).

### Redis 재고 게이트 끔(G0)·켬(G1) (2026-11-26, 재고 3,000 상품 하나에 초당 600회 20초)

| 판 | 시작 부하 | 실제 시도/초 | 주문 p99 | 결제 완료 | 정합성 |
|---|---|---|---|---|---|
| G0a 끔 | 3.9 | 295 | 1.96s | 2,999 | ✅ |
| G1a 켬 | 6.0 | 153 | 3.30s | 2,842 (쿠폰 예약 초과 158 → 해제) | ✅ |
| G0b 끔 | 10.7 | 173 | 2.61s | 3,000 | ✅ |
| G1b 켬 | 9.5 | 300 | 2.07s | 3,000 | ✅ |

- **효과가 잡음에 묻혔습니다.** 재고가 남은 동안의 요청은 모두 진짜 구매자라 게이트도 통과시키고, 품절 뒤 요청은 이미 "잠그기 전 거르기"가 돌려보냅니다(장바구니·대기 주문은 잠그고 재고를 읽은 뒤, **상품 행 잠금과 주문 쓰기 전에**). 표의 p99는 성공과 409를 섞었고 쿠폰은 20개에 나눠서, DB 유입 감소나 오거절률은 이 표로 판정할 수 없습니다(설계 리뷰 지적).
- **게이트는 코드에서 뺐습니다**(커밋 `bdb9f51`에 원본). 이득이 확인되지 않았는데 새 오거절 경합과 Redis 의존·테스트 비용만 남아서입니다(트래픽 단계 로드맵의 2단계).
- **로컬 측정은 여기까지.** 이 이상은 같은 설정끼리 두 배 흔들려서, 규모 판단은 69의 어림 계산(동시 처리 = 초당 요청 × 응답 시간, 한 행 상한 = 1초 ÷ 잠금 시간)으로 합니다.

### 결제 승인 시작 교착 고치기 전·뒤 (2026-11-27, 초당 50회 10초, `DUR=10s`)

| 판 | 결제 완료 | confirm 실패 | 승인 p99 | InnoDB 교착 |
|---|---|---|---|---|
| 전 | 497 / 500 | 3 (500, 교착) | 447ms | 있음 |
| 뒤 1 | 501 / 501 | 0 | 377ms | 없음 |
| 뒤 2 | 501 / 501 | 0 | 376ms | 없음 |

- **원인:** 주문 생성의 「이 사용자의 PENDING 주문 잠금」이 `idx_orders_user_id_status`(당시 이름 `ix_user_status`) 대신 `idx_orders_status_pay_deadline(status, pay_deadline)`을 탔습니다. 빈 표에서 시작해 통계가 두 인덱스를 같게 보기 때문입니다. 그러면 다른 사용자의 PENDING 행까지 보조 인덱스 → PK 순으로 잠급니다. 승인 시작은 주문 PK를 먼저 잠그고 `UPDATE`로 같은 행의 `ix_status_deadline` 항목을 잠그므로 순서가 엇갈립니다.
- JDBC 시절 쿼리(`SELECT id ...`)도 같은 실행 계획이라 원래 가능하던 교착입니다. 0건이던 것은 운이나 부하 모양 차이로 보고 더 가르지 않았습니다.
- **고침:** `FORCE INDEX (idx_orders_user_id_status)` 네이티브 쿼리로 그 사용자의 행만 잠급니다. 재시도로 덮지 않았습니다.
- 「뒤」 판 사이에 같은 `SALT`가 다시 나와 가입이 409로 모두 실패한 판이 하나 있어 버렸습니다(측정 대상과 무관).

## 읽은 것

1. **처음 막히는 곳은 outbox 릴레이입니다(초당 200회부터).** 결제는 끝났는데 쿠폰이 `USED`가 되기까지 몇 분씩 밀립니다. 정합성은 맞지만 "확정 지연"이 생깁니다.
2. **흐름 전체 상한은 약 초당 300회입니다.** 400회부터는 PG를 부르지 않는 주문 생성까지 같이 느려집니다. **막히는 곳이 Tomcat 스레드라는 처음 추정은 기각합니다.**
   - 처음 근거(초당 306회 × 회당 약 2.3초 ≈ 700 > 스레드 200)는 순환이었습니다. 306회/초는 이미 어딘가에서 막힌 뒤의 처리량이고 2.3초도 막혀서 늘어난 응답 시간입니다. 관측한 두 값의 곱은 원인이 무엇이든 성립하는 항등식이라 스레드가 모자라다는 증거가 못 됩니다. 진행 중인 흐름 수는 락·풀·다른 서비스에서 기다리는 것도 세므로 스레드 수와 바로 견줄 수도 없습니다.
   - 리틀의 법칙으로 막히기 전의 점유 시간에서 이론 상한을 세웁니다. 이론 상한 = 동시 처리 수(스레드 200) ÷ 점유 시간입니다. 승인 지연 300ms만 쥐면 200 ÷ 0.3 ≈ 667/초, 초당 200회 행의 주문·예약·승인 p99 합 355ms(16 + 20 + 319)면 563/초, 나머지 호출 세 개를 예약 p99와 비슷한 20ms씩으로 가정해 더하면 0.415초라 482/초입니다. 관측 약 300/초는 이 값의 45~62%라, 스레드가 먼저 바닥난다는 추정은 맞지 않습니다.
   - 막히는 곳은 아직 가리지 못했습니다. 풀 대기 지표(`hikaricp.connections.pending`)와 스레드 사용 수는 재지 않았고, 후보는 연결 풀 대기와 CPU 공유(위 머리말)입니다.
3. **상품 하나에 몰리면(400회) 상한이 249회로 떨어집니다.** 재고 행 조건부 UPDATE가 한 행에 줄을 섭니다. 초과 판매는 0입니다.
4. **릴레이 작업자를 4개로 늘리자 요청 경로가 오히려 느려졌습니다(200회 주문 p99 16ms → 320ms).** 릴레이는 HTTP를 보내는 동안 주문 DB 커넥션을 쥡니다. 그래서 작업자 4개가 풀 10개(측정 시점 기본값) 중 4개를 계속 차지하고, 쿠폰 서비스 풀(10)에도 부하가 더해진 것으로 추정합니다. 측정 중 DB 연결은 21개(두 풀 최대 + 1)였습니다.

5. **릴레이 분리 뒤: 작업자를 늘려도 요청 경로가 무너지지 않습니다.** 작업자 4개, 초당 300회의 주문 p99가 4.94초에서 102ms로 내려갔습니다. 흐름 상한도 300회 → 335회로 조금 올랐습니다.
6. **그래도 부하 중에는 릴레이가 승인을 못 따라갑니다(초당 300회에서 대기 증가).** 부하가 끝나면 초당 426건 이상으로 비우므로, 부하 중에는 쿠폰 서비스·CPU를 요청 경로와 나눠 쓰는 것이 한계로 보입니다. 노트북 한 대라서 분리 효과를 더 볼 수 없습니다.

7. **알림을 붙이자 새 병목은 사건 릴레이였고, 진짜 원인은 "쌓일수록 느려지는 집기 쿼리"였습니다.** 처리량이 아니라 실행 계획 문제라, 작업자를 늘렸다면 더 나빠졌을 것입니다.

## 다음에 바꿀 것 (지표 → 조치)

| 지표 | 넘은 값 | 조치 |
|---|---|---|
| outbox 대기 행 수, 가장 오래된 행 나이 | 초당 200회에서 증가 | ✅ 릴레이 분리(HTTP 동안 커넥션을 놓음) + 작업자 설정. 남은 것: 확정 지연을 지표로 노출하고 경보, 쿠폰 서비스에 명령 묶어 보내기(batch) |
| 승인 대기 중 스레드 수, 풀 대기(`hikaricp.connections.pending`) | 초당 300회에서 막히는 곳 확인 못 함(스레드 이론 상한 482~667/초에는 못 미침) | 풀·스레드 지표부터 재기. 스레드가 넘으면 승인 비동기화(202 + 결과 조회)나 승인 전용 스레드 풀 |
| 핫 상품 재고 행 잠금 대기 | 249회에서 상한 | 잠금 시간 실측 → 재고 행 나누기·입장 제한(Redis 선차감 게이트는 실험에서 효과를 판정하지 못하고 뺌) |

## 전시(display) 측정 M1~M6 (2026-11-29)

> **한 노트북에서 k6, display 두 대, order, MySQL 둘, Redis가 CPU를 나눠 쓴 값입니다.** 부하 발생기를 분리하지 않았으므로 행사(5,000/s) 합격은 「잠정」입니다. 시작 부하(`uptime`)는 5~9로, 다른 작업이 CPU를 나눠 썼습니다.

| 항목 | 값 |
|---|---|
| 기계 | Apple M5 Pro, 15코어, 24GB |
| display | JDK 25, `-Xms256m -Xmx512m`, 두 대(8085·8185, 관리 9085·9185), 직접 호출(gateway 경유 아님), k6가 번갈아 부름 |
| order | `run.sh up`의 한 대(18080, 실제 `/internal/v1/display/products`), 상품 200개 |
| 저장소 | display 전용 MySQL 8.4(3308), 전용 Redis 7.4(16381, `allkeys-lru` 256MB. 측정 뒤 `display.sh`는 Valkey 이미지로 바꿨고 이미지는 `tests/images.properties`), order·user는 `run.sh`의 MySQL(3307) |
| 지면 | 1~20번 30장(구좌 3 × 10), 21~40번 200장(구좌 4 × 50). `display.js`는 `constant-arrival-rate`, `discardResponseBodies` |

```bash
tests/load/checkout/run.sh up                   # order·user·coupon·notification, MySQL·Kafka
tests/load/display/display.sh up                # display 전용 MySQL·Redis, display 두 대
tests/load/display/display.sh seed              # 상품 200개와 지면 40개
tests/load/display/display.sh m1                # 단계 50/100/200/500/s × {20 균등, 1개} 각 60초
tests/load/display/display.sh m2                # 행사 1,000/2,000/5,000/s × {1개 90%, 20 균등} × {30장, 200장} 각 30초
tests/load/display/display.sh m3 empty|filled   # 두 대 재시작 뒤 콜드 복구(5,000/s, Redis 비움·채움) + 한 대 롤링(2,000/s)
tests/load/display/display.sh m4                # 편집·철회 반영 지연 각 100회(display-lag.js)
tests/load/display/display.sh m5 redis|order|db # Redis 정지 60초 / order SIGSTOP 150초 / display_db 정지 30초
tests/load/display/display.sh m6                # 주문 흐름 30/s 기준값 3회 + display 5,000/s 추가
tests/load/display/display.sh down
```

결과 줄은 `tests/load/out/display-results.txt`(git 제외)에 남고, 아래는 같은 값을 옮긴 것입니다. order 조회는 두 인스턴스의 `display_order_lookups_total` 증가분 ÷ 시간입니다.

| # | 입력 | 결과 | 합격선 |
|---|---|---|---|
| M1 단계 | 50·100·200·500/s 각 60초, 20 균등 | p99 3.2·2.5·1.2·0.9ms, 오류 0%, order 조회 0.62·0.38·0.67·0.67/s | p99 ≤ 50ms, 오류 ≤ 0.1%, order ≤ 5/s: **통과** |
| | 1개 | p99 1.1·1.1·1.2·1.0ms, 오류 0%, order 0.03/s | 통과 |
| M2 행사 | 1,000·2,000·5,000/s 각 30초(**60초가 아님**), 4개 조합 | 달성 100%, dropped 0, p99 0.3~1.1ms(최대 93ms), 오류 0%, display CPU 합 22~50%, order 조회 0.17~0.67/s(30장)·1.33/s(200장) | p99 ≤ 150ms, 오류 ≤ 0.5%, CPU ≤ 70%: **통과(잠정)** |
| M3 콜드 | 두 대 재시작 뒤 5,000/s 20초 | 비운 Redis: 20개 지면 첫 200 최대 312ms, 시작 뒤 0초 구간 실패 102건·1초 뒤 0, order 조회 합 20. 채운 Redis: 최대 146ms, 0초 구간 173건·이후 0, 합 20(Redis 채택 40) | 복구 ≤ 5초, 3초 뒤 오류 0, 합 ≤ 80: **통과** |
| M3 롤링 | 한 대만 다시 띄워 2,000/s 15초 | 0초 구간 13~27건(머리 첫 읽기가 기한 300ms를 넘는 503), 이후 0 | 기록 |
| M4 반영 | 편집·철회 각 100회 | 편집 p99 1.52초(최대 1.52), 철회 p99 1.51초(최대 1.51), 철회 뒤 200 0건, 시간 초과 0 | 편집 ≤ 5초, 철회 ≤ 3초·최대 ≤ 3.5초: **통과** |
| M5 Redis | 정지 60초, 1,000/s | 오류 0.000%, p99 0.9ms, order 조회 0.96/s | 통과 |
| M5 order | SIGSTOP 150초, 500/s | 카드 나이 60.3초에 `soldOut: null`, 120.6초에 503, 503은 마지막 약 60초(30,433건), 200 응답 p99 0.9ms, 재개 약 16초 뒤 200 복구(서킷 열림 30초), order 조회 0.86/s | 120초 503·60초 `null`: **통과** |
| M5 DB | `display_db` 정지 30초 | 정지 약 10초 뒤(머리 확인 10초) 503, 철회한 지면은 404 → 503 → 복구 뒤 404(200 한 번도 없음), 공개 지면은 503 → 복구 뒤 200 | 10초 뒤 503·복구 뒤 철회 404: **통과** |
| M6 공유 예산 | 주문 흐름 30/s 기준값 3회 vs display 5,000/s(콜드 포함) 추가 | 주문 p99 331·324·323ms → 330ms(+1%), display 쪽 4,978/s·오류 0.042%·order 조회 1.05/s | 주문 p99 +10% 이내: **통과(부분)** |

못 한 것: M5 「order 한 대 중지」(order 앞 라운드 로빈 프록시를 만들지 않음)와 「order 지연 700ms」(지연 주입 수단 없음, 대신 SIGSTOP 정지), M6의 catalog 검색 50/s·인기 1,000/s 기준값(catalog·OpenSearch 미기동), 부하 발생기를 분리한 5,000/s 확인, 풀 대기 지표(`hikaricp.connections.pending`)와 order 풀 24 판정. M5 order의 오류율 33.9%는 카드 120초가 지난 뒤의 503이 설계대로 나온 것이고 합격선의 「상태 표의 503 전환 제외」 대상입니다.

## display 전용 Redis·`display_db` 기동과 연결

display는 order의 MySQL·Redis와 따로 MySQL `display_db`와 전시 전용 Redis(이미지는 Valkey, `allkeys-lru`, 카드 캐시라 잃어도 무해)를 씁니다. `infra/monitoring/compose.yaml`은 관측 도구용이라 이 둘을 띄우지 않고, 지금까지는 `tests/load/display/display.sh up`과 시험(Testcontainers)에만 들어 있었습니다. 스크립트 없이 한 대를 직접 띄울 때의 명령입니다(스키마는 기동 때 Flyway가 `classpath:db/migration`로 만듭니다).

```bash
. tests/images.properties   # MYSQL_IMAGE·VALKEY_IMAGE(AWS 관리형이 지원하는 버전, 패치 고정)
docker run -d --name display-mysql -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=display_db \
  -p 127.0.0.1:3308:3306 $MYSQL_IMAGE --max-connections=200
docker run -d --name display-redis -p 127.0.0.1:16381:6379 $VALKEY_IMAGE \
  valkey-server --maxmemory 256mb --maxmemory-policy allkeys-lru
./gradlew :services:display:boot:bootJar
java -jar services/display/boot/build/libs/display-service.jar --spring.profiles.active=local --server.address=127.0.0.1 \
  --spring.datasource.url="jdbc:mysql://localhost:3308/display_db?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=1000&socketTimeout=3000" \
  --spring.data.redis.host=localhost --spring.data.redis.port=16381 \
  --display.order.base-url=http://localhost:8080 \
  --spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:8083/.well-known/jwks.json
```

| 항목 | 값 |
|---|---|
| DB 연결 옵션 | `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`는 시각을 UTC로 맞추고, `connectTimeout=1000&socketTimeout=3000`은 DB가 멈출 때 요청이 소켓에 매달리지 않게 합니다. 빼면 머리 확인 10초 계약이 어긋납니다 |
| Redis | display의 `application.yml` 기본은 `localhost:6381`입니다. 위 명령은 호스트 포트 16381(`display.sh`와 같음)이라 `--spring.data.redis.port`로 맞춥니다 |
| order | `--display.order.base-url`(기본 `http://localhost:8080`)과 서비스 토큰(`local` 프로필이면 `local-internal-service-token`, 아니면 `INTERNAL_SERVICE_TOKEN`) |
| 관리 포트 | `--management.server.port=9085`로 켜면 `/actuator/prometheus`가 루프백에 열립니다 |

연결 확인:

```bash
docker exec display-mysql mysql -uroot -proot display_db -e "SELECT id, status, content_version, min_serve_version FROM exhibitions"
docker exec display-redis valkey-cli --scan --pattern 'display:exhibition:v1:*'
curl -s -o /dev/null -w '%{http_code}\n' localhost:8085/api/v1/display/exhibitions/1   # 404면 정상(지면이 없음), 503이면 DB·Redis·order 연결 확인, 000이면 기동 전
```

## 두 대 운영 배포 조건

저장소의 기본 설정(gateway의 `application.yml`에 있는 display 주소 하나, 헬스 체크 없음)은 로컬용이라 아래는 **배포 설정에서 따로 정해야 하고** 이 저장소의 시험이 검증하지 않는 것입니다(코드 리뷰 125의 9). 측정 M3의 롤링과 `DisplayClockAndInstanceIT`의 한 대 이탈은 남은 서버를 직접 부르므로 gateway가 내려간 서버로 요청을 보내는 경우를 보지 않습니다.

| 조건 | 정할 것 | 근거·확인 |
|---|---|---|
| display 두 대와 gateway 연결 | gateway는 `GATEWAY_UPSTREAM_DISPLAY=http://display:8085` 하나만 쓰고 Service Connect가 display 태스크를 고르며 최근 연결이 실패한 태스크는 피합니다(05 「서비스 사이 호출」). 새 태스크는 essential 컨테이너의 헬스 체크가 통과해야 트래픽을 받으므로, 첫 읽기가 머리 읽기 기한(300ms)을 넘어 503이 나는 기동 직후 1초를 지나서 통과하도록 헬스 체크 경로를 정합니다(경로는 아직 미정, 05의 3절 「헬스 체크·지표」) | 헬스 체크가 없으면 태스크가 `UNKNOWN`으로 최대 8분 뒤에 트래픽을 받습니다(05의 출처 16). ALB → gateway → Service Connect 경로에서 태스크를 교체하는 동안 오류율을 봅니다 |
| 롤링 여유와 대수 상한 | 정상 display 2대를 지키며 교체하려면 추가 태스크 1대의 여유가 필요하므로 `minimumHealthyPercent` 100%·`maximumPercent` 150%로 두고(100%면 잠시 1대만 남고 AZ 재균형도 못 씀) 오토스케일 상한은 2입니다. 롤링 중 최대 3대가 order 한 대에 동시에 닿는 경우까지 보고 order의 display 몫(`commerce.product-read.display-concurrency`, 기본 2)을 3으로 올리며 DB 풀 여유(읽기 동시 실행 합 16 < 20)를 함께 봅니다 | 대수 계약 `D_peak × 1 ≤ (O − 1) × display-concurrency`(121의 9절, `D_peak` = 오토스케일 상한 + 롤링 추가 태스크, `O` = order 대수). 503 `PRODUCT_READ_BUSY`는 같은 order 인스턴스에서 display 몫이 찼을 때만 납니다. order 2대·몫 2에서는 `D_peak ≤ 2`, 몫 3에서는 `D_peak ≤ 3`입니다 |
| order 호출 경로 | display는 `DISPLAY_ORDER_BASE_URL=http://order:8080` 하나만 쓰고 order 태스크 고르기와 실패한 태스크 피하기는 Service Connect가 맡습니다. 서비스 이름 하나라 order 앞에 LB를 따로 두지 않습니다 | order 한 대가 빠져도 남은 한 대의 display 몫 안에 들어야 합니다(몫은 위 표의 `display-concurrency`). 어기면 order가 503 `PRODUCT_READ_BUSY`로 자기를 지키고 display는 카드 기한(120초) 안에서 낡은 카드를 씁니다 |
| order 세마포어와 Hikari 풀 공유 | display 몫 2칸은 일반 상품 조회 6칸과 따로 세지만 DB 커넥션 풀(order의 `application.yml` 기본 20)은 같이 씁니다. 기본의 읽기 동시 실행 합 15(6 + 1 + 3 + 2 + 판매 집계 3) < 20은 설정 합계 검사일 뿐이라, 피크에 주문·배치가 쓸 여유와 오토스케일로 order 주소가 늘 때의 주소별 포화는 따로 확인합니다 | `hikaricp.connections.pending`, `http_server_requests{uri="/internal/v1/display/products",status="503"}`, `display_order_lookups_total{result="busy"}`를 봅니다. display 조회는 상품 읽기 1초 + SKU 합계 1초의 SQL 상한을 가집니다 |
| 시계 | 인스턴스 시계를 NTP로 맞춥니다. 시계가 어긋나도 서버는 요청을 막지 않고(어긋남은 지표로만 봄) 예약 경계는 서버마다 어긋난 만큼 일찍·늦게 갈립니다 | `display_clock_offset_seconds`, `DisplayClockAndInstanceIT` |
| 노출 범위 | 서비스 포트를 바깥에 열지 않고 gateway만 공개합니다. `/internal/v1/display/products`는 gateway에 라우트가 없고 서비스 토큰이 필요합니다 | `DisplayExhibitionEndToEndTest` |
| 철회 종단 시간 | 캐시(`Cache-Control: max-age` 최대 3초)를 포함한 철회 → 마지막 200 시간은 배포 환경에서 재야 합니다 | 목표 6초, 계약 10초 |
