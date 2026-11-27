# 모니터링

SLO 6개, 알림 4개, 대시보드 2장이 전부입니다. Prometheus가 서비스 6개(order, coupon, notification, user, catalog, gateway)의 관리 포트를 15초마다 긁고, Grafana가 읽습니다. Alertmanager는 없어서 알림은 Prometheus·Grafana 화면으로만 봅니다.

## 기동

서비스는 관리 포트를 **실행 인수로 켭니다.** 기본값은 `-1`(닫힘)이라 인수를 빼먹으면 대상이 DOWN으로 보입니다. 관리 포트는 `127.0.0.1`에만 열리고 `/actuator/prometheus` 하나만 노출합니다.

| 서비스 | 주 포트 | 관리 포트 인수 |
|---|---|---|
| order | 8080 | `--management.server.port=9080` |
| coupon | 8081 | `--management.server.port=9081` |
| notification | 8082 | `--management.server.port=9082` |
| user | 8083 | `--management.server.port=9083` |
| catalog | 8084 | `--management.server.port=9084` |
| gateway | 8000 | `--management.server.port=9000` |

```bash
cd monitoring
docker compose up -d        # Prometheus http://127.0.0.1:9090, Grafana http://127.0.0.1:3000(로그인 없이 읽기 전용)
docker compose down         # 데이터는 이름 있는 볼륨에 남습니다. 지우려면 down -v
```

셸에 `MANAGEMENT_SERVER_PORT` 환경변수가 남아 있으면 조심합니다. gateway 프로세스는 그 값과 다른 양수 포트를 인수로 줘도 환경변수 포트로 관리 서버가 열렸고(실측), `-1`은 인수가 이겼습니다. 서비스를 띄우는 셸에서는 이 변수를 지우고(`unset MANAGEMENT_SERVER_PORT`) 인수로만 줍니다.

`load-test/run.sh up`은 서비스 네 개를 위 관리 포트(9080~9083)로 띄웁니다. catalog·gateway는 그 판에 없으니 대상 `up`이 0으로 보이는 것이 정상입니다.

Docker Desktop은 컨테이너에서 `host.docker.internal`로 호스트의 루프백 바인딩 포트에 닿습니다(확인함). 안 닿는 환경이면 **주소를 풀지 말고** Prometheus·Grafana를 호스트 프로세스로 실행하고 `prometheus.yml`의 `host.docker.internal`을 `127.0.0.1`로 바꿉니다. gateway에는 보안 계층이 없어 루프백 바인딩이 유일한 보호입니다.

Prometheus 보존 기간은 35일입니다(SLO 28일 창을 계산하려고). 컨테이너를 지워도 볼륨이 남아 있으면 창이 이어지고, 볼륨까지 지우면 처음부터 채워집니다.

## 화면 읽는 법

**운영**(`commerce-ops`): 하루 한 번, 배포·부하 시험 뒤에 봅니다.

- 「울리는 알림」이 비어 있으면 정상입니다. page는 지금 보고, ticket은 오늘 안에 봅니다.
- 「SLO 현황」의 예산 잔량이 10% 미만(빨강)이면 그 SLO를 가장 많이 태운 원인 1건을 먼저 처리합니다. 1시간 번레이트가 1이면 예산을 딱 소진하는 속도이고 14.4가 page 기준입니다.
- 요청형 SLO(`order-request`, `coupon-request`)는 부하가 없으면 「데이터 없음」이 정상입니다. 신선도형 4개는 요청이 없어도 항상 계산됩니다.
- 「관측률」이 100%보다 많이 낮으면 Prometheus가 꺼져 있던 구간이 달성률에서 빠진 것입니다.

**장애 확인**(`commerce-incident`): 알림이 울렸을 때, 느리다고 느낄 때 봅니다. 위에서 아래로 증상 → 최근 재시작 → 외부 의존(서킷) → 포화(풀·스레드·lag) → 적체·ERROR 로그 순서이고, `서비스` 변수로 거릅니다. 맨 아래 접힌 「개발」 행은 지연 버킷 분포·풀 점유·GC·CPU입니다.

## SLO

| SLO(`slo` 라벨) | 목표 28일 | 좋은 사건 |
|---|---|---|
| `order-request` | 99.5% | order의 주문·장바구니·결제 요청 중 5xx와 결제 확인 중(202)이 아니고 1초 이내 |
| `coupon-request` | 99% | coupon의 발급·선착순·내 쿠폰 요청 중 5xx가 아니고 1초 이내 |
| `coupon-followup` | 99% | `coupon-command`·`first-come` 적체 나이가 각각 120초 이하인 분 |
| `notification-fresh` | 99% | `order-event`·`notification` 적체 나이가 각각 60초 이하인 분 |
| `payment-safety` | 99.5% | `payment-recheck` 180초, `reconcile` 30분 이하인 분 |
| `catalog-fresh` | 99% | `index-lag` 60초, `popular-snapshot` 30초 이하인 분 |

모든 임계와 목표는 첫 값이라 2~4주 관측 뒤에 조정합니다. 429는 유효 요청에서 뺍니다. 신선도형은 필수 시리즈가 빠진 분을 나쁨으로 셉니다(서비스를 안 띄운 SLO는 나쁨).

`commerce_backlog_age_seconds{pipeline}`는 아직 끝나지 않은 가장 오래된 항목의 나이(초)입니다. 서비스마다 15초 주기로 DB(catalog는 OpenSearch·Redis)를 읽어 메모리에 두고, 스크레이프는 그 값으로 나이만 계산합니다. 갱신이 실패하면 나이가 계속 늘어납니다.

## 규칙 검증

```bash
cd monitoring/prometheus
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 check config prometheus.yml
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 check rules --lint=all rules/slo-recording.yml rules/slo-alerts.yml
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 test rules tests/slo-test.yml
```

시험 11개: 요청형 전면 실패, 100건 미만 억제, confirm 202·200, 필수 pipeline 하나 누락, 전부 누락, 재기동 직후 구간, 이중 노출에서 한쪽 정지, TargetDown, S6 두 임계. 알림 발화는 이 시험으로, 값의 방향은 k6로 확인합니다(30초 부하로는 page 조건에 닿지 않는 것이 정상입니다).

## 부하 대조 (2026-11-28, 노트북 한 번씩, 방향·단위 확인용)

`load-test/run.sh up` 뒤 compose의 Prometheus가 서비스 네 개를 긁은 상태에서 k6 30초를 두 판 돌렸습니다. 값은 5분 창의 `slo:good_events:5m ÷ slo:valid_events:5m`(S1)이고 정확한 일치는 주장하지 않습니다(k6 요약은 단계별 p99이고 S1은 여섯 경로의 합산).

| 판 | 시작 부하(1분) | 실제 회/초 | k6 단계 p99(주문·예약·승인) | 5xx·202 | S1 5분 달성 | `coupon-command` 나이 |
|---|---|---|---|---|---|---|
| 초당 100, 상품 20개 | 4.03 | 94.9 (드롭 50) | 61ms·1.14s·392ms | 0·0 | 100% | 최대 10.3초, 끝에 5.8초 |
| 초당 400, 상품 1개 | 7.10 | 97.9 (드롭 8,433) | 3.81s·5.63s·4.07s | 0·0 | 93.5% | 최대 22.4초, 끝에 3.4초 |

- 두 판 모두 정합성 조회는 재고 불일치 0, 승인 없는 `PAID` 0, 실패 outbox 0이었습니다.
- 과부하 판에서 S1이 내려가고 신선도형 나이는 올랐다 내려왔습니다. 임계(120초)에는 닿지 않았습니다. 다른 작업이 CPU를 같이 써서 시작 부하가 높았으므로 숫자는 방향만 읽습니다.
- 첫 몇 분의 신선도형 오류율(0.2~0.6)은 서비스를 띄우기 전 구간이 「나쁨」으로 기록된 것입니다.

## 쿼리 모음 (Explore)

```promql
# 서비스·상태별 요청량
sum by (application, status) (rate(http_server_requests_seconds_count[5m]))

# 1초 이내 비율 (SLI 경계는 le="1.0")
sum(rate(http_server_requests_seconds_bucket{application="order",le="1.0"}[5m])) / sum(rate(http_server_requests_seconds_count{application="order"}[5m]))

# 결제 확인 중(202) 비율
sum(rate(http_server_requests_seconds_count{application="order",status="202"}[5m])) / sum(rate(http_server_requests_seconds_count{application="order"}[5m]))

# 적체 나이
max by (pipeline) (commerce_backlog_age_seconds)

# 서킷 열림, 차단 수
resilience4j_circuitbreaker_state{state="open"} == 1
sum by (name) (increase(resilience4j_circuitbreaker_not_permitted_calls_total[5m]))

# DB 풀 대기와 시간 초과
hikaricp_connections_pending
increase(hikaricp_connections_timeout_total[5m])

# Kafka lag (그룹 이름은 client_id에 들어 있습니다)
kafka_consumer_fetch_manager_records_lag_max

# 재시작 시각
process_start_time_seconds
```

## 알려진 한계

- 요청형 SLO는 서비스가 처리한 지정 HTTP 요청만 셉니다. gateway가 만든 429·업스트림 오류, 보안 필터에서 끝나는 401(`uri=UNKNOWN`)은 들어가지 않습니다.
- `catalog-fresh`의 `index-lag`는 마지막으로 색인한 사건의 `occurredAt` 나이(검색 응답의 `indexLagSeconds`와 같은 정의)라서, 상품 사건이 60초 넘게 없으면 백로그가 없어도 나빠집니다.
- 갱신 쿼리가 업무 DB 풀을 같이 씁니다. 풀이 막히면 신선도형도 같이 나빠집니다.
- `ErrorLogs`는 거칠어서 이름만으로 조치할 수 없습니다. 한 주에 조치 없이 닫은 ticket이 3번 넘으면 알림을 빼고 패널로만 둡니다.
