# 모니터링

SLO 6개, 알림 4개, 대시보드 2장이 전부입니다(SLO의 정의와 오류 예산 정책은 [07-slo](../../docs/architecture/07-slo.md), 이 폴더는 그 정의를 계산하는 규칙과 화면). Prometheus는 서비스 7개(order, coupon, notification, user, catalog, display, gateway)의 관리 포트에서 15초마다 지표를 수집하고 Grafana는 그 지표를 읽습니다. Alertmanager는 없어서 알림은 Prometheus·Grafana 화면으로만 봅니다.

## OpenTelemetry Java agent 도입 시

현재 지표는 Micrometer가 기록하고 Prometheus가 수집합니다. Java agent와 OTLP 수집기는 이 저장소의 실행 구성에 없습니다. 에이전트를 도입할 때는 먼저 주문 요청이 HTTP·DB·Kafka 중 어디에서 지연됐는지 추적으로 확인합니다. 기존 SLO는 같은 지표로 계속 계산할 수 있습니다.

추적을 보낼 OTLP 수신 주소와 agent JAR를 준비한 뒤 각 서비스 JVM에 `-javaagent:<JAR 경로>`를 전달합니다. `OTEL_SERVICE_NAME`에는 서비스 이름을, `OTEL_EXPORTER_OTLP_ENDPOINT`에는 수신 주소를 지정합니다. 추적만 도입하는 동안에는 `OTEL_METRICS_EXPORTER=none`과 `OTEL_LOGS_EXPORTER=none`으로 중복 전송을 피합니다. [Java SDK 설정](https://opentelemetry.io/docs/languages/java/configuration/)

결제 장애 때는 `payment-recheck`와 `reconcile`을 함께 봅니다. 전자는 자동 복구 대상의 가장 오래된 갱신 시각, 후자는 마지막으로 끝낸 거래 대사 구간을 기준으로 계산합니다. 수동 검토로 넘어간 결제는 두 지표가 정상이어도 남을 수 있으므로 `payment_attempts`의 `MANUAL_REVIEW`를 별도로 확인합니다.

## 기동

서비스는 관리 포트를 **실행 인수로 켭니다.** 기본값은 `-1`(닫힘)이라 인수를 빼먹으면 대상이 DOWN으로 보입니다. `local` 프로필은 관리 포트를 `127.0.0.1`에만 열고(`application-local.yml`) `/actuator/prometheus` 하나만 노출합니다. 앱은 바인딩 주소를 검사하지 않으므로 **local이 아닌 환경에서는 관리 포트가 모든 주소에 열립니다.** 운영에서는 보안 그룹으로 수집기(AMP 수집기·사이드카)에서만 관리 포트로 들어오게 막아야 합니다. 엔드포인트 접근 기본값도 `none`이라 `management.endpoints.web.exposure.include`를 넓혀도 prometheus 밖은 열리지 않습니다.

| 서비스 | 주 포트 | 관리 포트 인수 |
|---|---|---|
| order | 8080 | `--management.server.port=9080` |
| coupon | 8081 | `--management.server.port=9081` |
| notification | 8082 | `--management.server.port=9082` |
| user | 8083 | `--management.server.port=9083` |
| catalog | 8084 | `--management.server.port=9084` |
| display | 8085 | `--management.server.port=9085`(두 번째 인스턴스는 8185·`9185`, 아래 「display 지표」) |
| gateway | 8000 | `--management.server.port=9000` |

```bash
cd infra/monitoring
docker compose up -d        # Prometheus http://127.0.0.1:9090, Grafana http://127.0.0.1:3000(로그인 없이 읽기 전용)
docker compose down         # 데이터는 이름 있는 볼륨에 남습니다. 지우려면 down -v
```

서비스를 띄우는 셸에서는 `MANAGEMENT_SERVER_PORT`·`MANAGEMENT_SERVER_ADDRESS` 환경변수를 지우고(`unset`) 인수로만 줍니다. 다른 값이 남아 있으면 엉뚱한 포트가 열릴 수 있습니다(알려진 한계 참고).

`tests/load/checkout/run.sh up`은 서비스 네 개를 위 관리 포트(9080~9083)로 띄웁니다. catalog·gateway를 띄우지 않아 발생하는 알림은 알려진 한계에 적었습니다.

Docker Desktop 컨테이너에서 `host.docker.internal`로 호스트의 루프백 포트에 접속할 수 있음을 확인했습니다. 안 닿는 환경이면 **주소를 풀지 말고** Prometheus·Grafana를 호스트 프로세스로 실행하고 `prometheus.yml`의 `host.docker.internal`을 `127.0.0.1`로 바꿉니다. gateway에는 보안 계층이 없어 바인딩 주소(local은 루프백, 운영은 보안 그룹)가 유일한 보호입니다.

Prometheus 보존 기간은 35일입니다(SLO 28일 창을 계산하려고). 컨테이너를 지워도 볼륨이 남아 있으면 창이 이어지고, 볼륨까지 지우면 처음부터 채워집니다.

## 화면 읽는 법

**운영**(`commerce-ops`): 하루 한 번, 배포·부하 시험 뒤에 봅니다.

- 「울리는 알림」이 비어 있으면 정상입니다. page는 지금 보고, ticket은 오늘 안에 봅니다.
- 「SLO 현황」의 예산 잔량이 30% 미만(주황)·10% 미만(빨강)일 때 할 일은 [07-slo](../../docs/architecture/07-slo.md) 4절 오류 예산 정책입니다. 1시간 번레이트가 1이면 예산을 딱 소진하는 속도이고 14.4가 page 기준입니다([07-slo](../../docs/architecture/07-slo.md) 3절).
- 요청형 SLO(`order-request`, `coupon-request`)는 부하가 없으면 「데이터 없음」이 정상입니다. 신선도형 4개는 요청이 없어도 항상 계산됩니다.
- 「관측률」이 100%보다 많이 낮으면 Prometheus가 꺼져 있던 구간이 달성률에서 빠진 것입니다.

**장애 확인**(`commerce-incident`): 알림이 울렸을 때, 느리다고 느낄 때 봅니다. 위에서 아래로 증상 → 최근 재시작 → 외부 의존(서킷) → 포화(풀·스레드·lag) → 적체·ERROR 로그 순서이고, `서비스` 변수로 거릅니다. 맨 아래 접힌 「개발」 행은 지연 버킷 분포·풀 점유·GC·CPU입니다.

## SLO

SLO 6개의 정의(목표 28일, 좋은 사건), 판정 규칙의 이유, 번레이트 알림, 오류 예산 정책, 아직 없는 SLO 후보, SLO별 규칙·패널 대응표는 [docs/architecture/07-slo.md](../../docs/architecture/07-slo.md)로 옮겼습니다. 이 폴더의 `prometheus/rules/`가 그 정의를 계산하고, 값은 아래 「화면 읽는 법」의 두 대시보드로 봅니다.

## 배포 점검

서비스를 띄운 뒤 한 번 확인합니다.

```bash
lsof -nP -iTCP:9080 -sTCP:LISTEN     # local 프로필이면 관리 포트가 127.0.0.1에만 붙어 있어야 합니다(서비스별로 9081~9085, 9000)
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:9080/actuator/env   # 200이 아니어야 합니다(401·403·404)
```

- order·coupon·notification의 DB 읽기는 `application.yml`의 Hikari `connection-timeout`(3초)과 `data-source-properties.socketTimeout`(30초)으로 끊습니다(`DataSourceTimeoutIT`가 확인). URL이 아니라 풀 설정에 둔 것은 운영이 URL을 덮어써도 남기려는 것이고, 같은 키가 URL에 있어도 이 값이 이깁니다. 갱신기는 서비스마다 스레드 하나가 순서대로 읽으므로 응답이 멈춘 DB에서는 그 읽기가 최대 30초 뒤 실패해 경고를 남기고 다음 주기에 다시 읽으며(남는 연결은 서비스당 하나), 그동안 나이는 계속 늘어납니다. 값을 바꾸려면 `--spring.datasource.hikari.data-source-properties.socketTimeout=…`로 덮어씁니다.
- gateway는 보안 계층이 없어 바인딩 주소가 보호의 전부입니다(`prometheus` 엔드포인트는 접근 `read-only`로 열려 있음). `local` 프로필 밖에서 관리 포트를 열면 모든 주소에 열리므로 위 명령으로 바인딩 주소를, 운영에서는 보안 그룹을 꼭 확인합니다.

## display 지표

SLO·알림은 아직 없고(후보는 [07-slo](../../docs/architecture/07-slo.md) 5절의 `display-request`) 합격선은 `tests/load/display/display.js`의 임계값과 `tests/load/README.md`에서 봅니다. 기본 대상은 한 대(`9085`)뿐입니다. 두 번째 display를 띄우면 `prometheus/prometheus.yml`의 display 대상 아래에 `- targets: ["host.docker.internal:9185"]`와 `labels: {application: display, role: all, instance_name: display-2}`를 추가합니다(안 그러면 두 번째 인스턴스는 긁히지 않고, 반대로 대상만 넣고 띄우지 않으면 `TargetDown`이 울립니다).

| 지표 | 라벨 | 볼 때 |
|---|---|---|
| `display_exhibition_responses_total` | `outcome` = served·stale·not_visible·unavailable·empty | 오류율(unavailable), 낡은 카드(stale), 빈 지면(empty) |
| `display_cache_requests_total` | `layer` = head·value·redis, `result` = hit·miss·error | 적중률, Redis 오류 |
| `display_order_lookups_total` | `result` = ok·busy·timeout·error·circuit_open | order 원본 조회량(합격선 평균 5회/s) |
| `display_assembly_total` | `trigger` = cold·soft·version·prime·prewarm·publish, `result` = ok·fail·expired | 조립 횟수와 만료 |
| `display_head_read_seconds` | — | 머리 읽기 시간(`histogram_quantile`로 p99) |
| `display_value_age_seconds` | — | 서빙 중인 카드의 최대 나이(120초 대비) |
| `display_clock_offset_seconds` | — | 인스턴스 시계 - DB `NOW(6)`. 어긋나도 요청은 실패시키지 않고 이 값으로만 봅니다. 알림은 `abs(display_clock_offset_seconds)`가 1초 넘는 상태가 몇 분 이어질 때 울리게 두는 것이 좋습니다(아직 규칙은 없음) |
| `display_assembly_queue` | — | 조립 대기열 길이(상한 32) |

order 쪽 포화는 `http_server_requests_seconds_count{uri="/internal/v1/display/products",status="503"}`이고, 조립이 연달아 실패하거나 값이 128KB를 넘으면 `ALERT` 로그가 남습니다. `display.edit.visible.lag`과 `display.response.bytes`는 만들지 않았습니다(편집 반영 지연은 M4가 두 인스턴스를 직접 폴링해서 재고, 응답 크기는 값 크기 검사가 막습니다).

## 규칙 검증

```bash
cd infra/monitoring/prometheus
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 check config prometheus.yml
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 check rules --lint=all rules/slo-recording.yml rules/slo-alerts.yml
docker run --rm --entrypoint promtool -v "$PWD":/w -w /w prom/prometheus:v3.16.0 test rules tests/slo-test.yml
```

시험 12개: 요청형 전면 실패, 100건 미만 억제, confirm 202·200, 필수 pipeline 하나 누락, 전부 누락, 재기동 직후 구간, 이중 노출에서 한쪽 정지·한쪽 NaN, TargetDown, 색인 사건 없이 `index-lag`만 커져도 S6 정상, 랭킹 스냅샷 30초 임계. 알림 발화는 이 시험으로, 값의 방향은 k6로 확인합니다(30초 부하로는 page 조건에 닿지 않는 것이 정상입니다).

## 부하 대조 (2026-11-28, 노트북 한 번씩, 방향·단위 확인용)

`tests/load/checkout/run.sh up` 뒤 compose의 Prometheus가 서비스 네 개를 긁은 상태에서 k6 30초를 두 판 돌렸습니다. 값은 5분 창의 `slo:good_events:5m ÷ slo:valid_events:5m`(S1)이고 정확한 일치는 주장하지 않습니다(k6 요약은 단계별 p99이고 S1은 여섯 경로의 합산).

| 판 | 시작 부하(1분) | 실제 회/초 | k6 단계 p99(주문·예약·승인) | 5xx·202 | S1 5분 달성 | `coupon-command` 나이 |
|---|---|---|---|---|---|---|
| 초당 100, 상품 20개 | 4.03 | 94.9 (드롭 50) | 61ms·1.14s·392ms | 0·0 | 100% | 최대 10.3초, 끝에 5.8초 |
| 초당 400, 상품 1개 | 7.10 | 97.9 (드롭 8,433) | 3.81s·5.63s·4.07s | 0·0 | 93.5% | 최대 22.4초, 끝에 3.4초 |

- 정합성을 조회한 결과, 두 판 모두 재고 불일치 0, 승인 없는 `PAID` 0, 실패 outbox 0이었습니다.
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

# 동시 실행 상한(격벽) 남은 자리, 0이면 가득 차 새 요청을 바로 거절하는 중
resilience4j_bulkhead_available_concurrent_calls == 0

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
- 갱신 쿼리가 업무 DB 풀을 같이 씁니다. 풀이 막히면 신선도형도 같이 나빠집니다.
- `ErrorLogs`는 거칠어서 이름만으로 조치할 수 없습니다. 라이브러리 ERROR와 500으로 매핑한 업무 실패(`BaseException`)도 같이 세므로 서비스 로그의 ERROR 원문을 읽고 판단합니다. 한 주에 조치 없이 닫은 ticket이 3번 넘으면 알림을 빼고 패널로만 둡니다.
- 대사 불일치 로그에는 이제 불일치 종류와 시도 ID만 남깁니다. 다만 `reconciliation_items`의 스냅샷 열에는 PG 결제 객체 문자열이 그대로 저장돼 있어 결제 키를 DB 접근 권한으로만 보호합니다.
- 관리 포트 환경변수: `MANAGEMENT_SERVER_PORT`가 있는 셸에서 gateway에 다른 양수 포트를 인수로 줬을 때 환경변수 포트가 열린 일이 있었지만, Boot의 일반 우선순위(실행 인수가 환경변수보다 위)와 달라 원인을 확정하지 못했습니다. e2e는 양수 관리 포트 시험에서만 이 변수를 지웁니다. 서비스를 띄우는 셸에서 변수를 지우는 것이 대처입니다.
- 서비스 4개만 띄우는 부하 시험(`tests/load/checkout/run.sh up`)에서도 Prometheus는 여섯 대상을 긁으므로 catalog·gateway의 `TargetDown`(3분 뒤)과 catalog 미기동으로 나빠지는 `ranking-fresh`가 울립니다. 이 시험 중에는 두 알림을 소음으로 보거나, 띄운 네 대상만 넣은 `prometheus.yml`로 Prometheus를 따로 띄웁니다.
- 요청형 SLO의 분자·분모는 `uri`와 `status`만 보고 HTTP 메서드를 나누지 않습니다. Spring MVC는 GET 매핑으로 HEAD도 처리하므로 설계에 없는 HEAD·OPTIONS 요청이 많아지면 좋은 사건·유효 사건 수가 설계보다 늘 수 있습니다. 그런 트래픽이 보이면 여섯 창의 selector에 `method`를 더합니다.
- 관리 포트 시험은 익명 요청의 401·403·404를 모두 「열리지 않음」으로 받아들이고(인증 거절과 엔드포인트 부재를 구분하지 않음), 노출 목록을 와일드카드로 넓히는 시험은 user만 부팅해 확인합니다. 나머지 서비스·gateway는 같은 yml 설정을 쓰고, gateway 시험(`GatewayManagementTest`)은 관리 포트의 `prometheus` 노출과 주 포트의 `/actuator` 차단만 확인합니다. 관리 포트의 바인딩 주소·접근 범위는 앱도 시험도 검사하지 않으므로 수집기 보안 그룹으로 제한합니다.
