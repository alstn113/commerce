# 07. SLO: 무엇을 얼마나 지키기로 했나

[← 아키텍처 안내](README.md) · [이전: 06 횡단 관심사](06-crosscutting.md)

> **결론:** 지키기로 한 목표는 SLO 6개(요청형 2·신선도형 4, 28일 창)입니다. 정의와 예산 정책은 이 문서가, 계산은 `infra/monitoring/prometheus/rules/`가, 실행과 화면은 [모니터링 안내](../../infra/monitoring/README.md)가 맡습니다. 오류 예산 잔량이 30% 밑이면 위험한 배포 전에 되돌릴 방법을 정하고, 10% 밑이면 위험한 배포와 기능 작업을 멈추고 가장 많이 태운 원인 1건부터 고칩니다. 외부 고객 계약이 없어 SLA는 없고, 전시 읽기·검색·gateway의 SLO는 아직 없습니다(5절). 목표와 임계는 모두 첫 값이라 2~4주 관측한 뒤 조정합니다.

**이 문서가 답하는 질문:** 무엇을 얼마나 지키기로 했고, 오류 예산이 줄면 무엇을 멈추고, 어느 규칙과 화면이 그것을 재나.

표기: `[판단]`은 내가 정한 선택이고 `[계산]`은 규칙의 값으로 계산한 것입니다. AWS에 배포한 적이 없어 목표는 운영 관측이 아니라 부하 시험(노트북 1대, [tests/load](../../tests/load/README.md))과 규칙 시험(`promtool test rules`)으로만 확인했습니다.

## 1. 용어와 SLA — SLA는 없음

- **SLI**(서비스 수준 지표): 사용자가 겪는 품질을 비율로 잰 값입니다. 좋은 사건 ÷ 유효 사건이고, 2절 표의 「좋은 사건」이 그 정의입니다.
- **SLO**(서비스 수준 목표): SLI가 28일 창에서 넘어야 할 목표입니다. 오류 예산은 `1 − 목표`이고, 그 창에서 나쁜 사건을 써도 되는 몫입니다.
- **SLA**(서비스 수준 협약): 고객과 맺고 어기면 보상하는 계약입니다.

**SLA는 없습니다.** 실사용자와 외부 고객이 없는 학습 저장소이고 결제도 가짜 PG라서 맺은 계약이 없습니다. 계약을 맺게 되면 SLA는 SLO보다 느슨하게 잡습니다. SLO는 우리가 먼저 알아채려는 내부 목표이고 SLA는 어기면 보상이 나가는 약속이라, 둘이 같으면 SLO를 어기는 순간이 곧 계약 위반이어서 손쓸 틈이 없기 때문입니다(예: SLO 99.5%에 SLA 99%. 수치는 예시).

**전제.** 목표는 모든 서비스가 태스크 2대 이상·2 AZ에 놓인다는 배치([05](05-deployment-aws.md))를 전제로 정했습니다. 태스크 하나나 AZ 하나가 사라지거나 롤링 배포 중이어도 정상 용량이 남는 배치이므로, 그 때문에 사용자 오류가 나서 예산이 줄면 용량 부족이나 배포 실수로 보고 예산을 태운 것으로 셉니다 `[판단]`.

## 2. SLO 6개 — 정의

| SLO(`slo` 라벨) | 종류 | 목표 28일 | 허용 오류 | 좋은 사건 |
|---|---|---|---|---|
| `order-request` | 요청형 | 99.5% | 0.5% | order의 주문서·주문·장바구니·결제 요청 중 5xx와 결제 확인 중(202)이 아니고 1초 이내 |
| `coupon-request` | 요청형 | 99% | 1% | coupon의 발급·선착순·내 쿠폰 요청 중 5xx가 아니고 1초 이내 |
| `coupon-followup` | 신선도형 | 99% | 1% | `coupon-command`·`first-come` 적체 나이가 각각 120초 이하인 분 |
| `notification-fresh` | 신선도형 | 99% | 1% | `order-event`·`notification` 적체 나이가 각각 60초 이하인 분 |
| `payment-safety` | 신선도형 | 99.5% | 0.5% | `payment-recheck` 180초, `reconcile` 30분 이하인 분 |
| `ranking-fresh` | 신선도형 | 99% | 1% | 랭킹 스냅샷 신선도: `popular-snapshot` 나이가 30초 이하인 분 |

요청형의 유효 사건은 해당 요청 전부에서 429를 뺀 것이고, 신선도형은 1분마다 「좋음/나쁨」을 하나씩 셉니다.

- **전부 첫 값입니다.** 모든 임계와 목표는 2~4주 관측한 뒤에 조정합니다.
- **429는 유효 요청에서 뺍니다.** 요청 제한은 의도된 보호라 사용자 실패로 세지 않습니다. 대신 전량 차단이면 요청형 SLO가 「데이터 없음」이 되므로 `commerce-ops`의 「429 건수 (1시간)」 패널에서 따로 봅니다.
- **신선도형은 필수 시리즈가 빠진 분을 나쁨으로 셉니다.** 서비스를 안 띄운 SLO는 나쁨입니다.
- **같은 pipeline을 여러 인스턴스가 내면 인스턴스마다 임계를 먼저 비교합니다.** 하나라도 넘거나 NaN이면 나쁨이라, 갱신이 멈춘 인스턴스를 다른 인스턴스의 정상 값이 가리지 못합니다. 반대로 한 인스턴스의 시리즈만 통째로 사라지면 남은 인스턴스가 좋을 때 좋음으로 셉니다. 이 경우는 `TargetDown`(3분)이 잡고, 식에서 읽은 것이며 시험은 없습니다.
- **`index-lag`(마지막으로 색인한 상품 사건의 나이)은 SLO에 넣지 않았습니다.** 상품 변경이 없으면 적체가 없어도 나이가 계속 늘어나 정상 상태에서 page가 울립니다. 게이지는 남아 있고 `commerce-incident`의 적체 나이 패널에서만 봅니다. 검색 반영이 늦다는 신고가 있으면 이 값과 `catalog` 로그를 같이 봅니다. 검색 응답에는 색인 지연(`indexLagSeconds`)을 싣지 않으므로 요청마다 OpenSearch에 최댓값 집계를 보내지 않고, 이 게이지만 15초마다 읽습니다.
- **`commerce_backlog_age_seconds{pipeline}`는 신선도형 SLI의 원천입니다.** 아직 끝나지 않은 가장 오래된 항목의 나이(초)이고, 서비스마다 15초 주기로 DB(catalog는 OpenSearch·Redis)를 읽어 메모리에 두며, 스크레이프는 그 값으로 나이만 계산합니다. 갱신이 실패하면 나이가 계속 늘어납니다.

SLI가 못 보는 것(gateway가 만든 429·업스트림 오류, 보안 필터에서 끝나는 401, HTTP 메서드를 나누지 않는 것)은 [모니터링 안내의 알려진 한계](../../infra/monitoring/README.md#알려진-한계)에 있습니다.

## 3. 번레이트 알림 — 예산이 빨리 새면 알린다

번레이트는 그 창의 오류율 ÷ 허용 오류율입니다. 1이면 28일 동안 예산을 딱 소진하는 속도입니다. 규칙은 `infra/monitoring/prometheus/rules/slo-alerts.yml`입니다.

| 알림 | 심각도 | 조건(번레이트가 모두 넘을 때) | 지속 | 이 속도가 창 동안 이어지면 쓰는 28일 예산 `[계산]` |
|---|---|---|---|---|
| `SloBurnPage` | page | 1시간 > 14.4배 **그리고** 5분 > 14.4배 | 2분, 해소 뒤 10분 더 유지(`keep_firing_for`) | 1시간 × 14.4 → 약 2.1% |
| `SloBurnTicket` | ticket | (6시간 > 6배 **그리고** 30분 > 6배) **또는** (3일 > 1배 **그리고** 6시간 > 1배) | 15분 | 6시간 × 6 → 약 5.4%, 3일 × 1 → 약 10.7% |

- 긴 창만 보면 사고가 끝난 뒤에도 한참 울려서, 짧은 창(5분·30분·6시간)도 같이 넘을 때만 울립니다 `[판단: 규칙의 의도]`.
- 같은 `slo`의 page가 울리는 동안 ticket은 울리지 않습니다(`unless`).
- 요청형은 유효 요청이 창 안에 100건 미만이면 울리지 않습니다(page는 1시간 창, ticket은 6시간 창). 신선도형은 요청과 무관하게 항상 계산합니다.
- 알림 4개 중 나머지 둘은 SLO가 아닙니다. `TargetDown`(page)은 `up{job="commerce"} == 0`이 3분 이어질 때, `ErrorLogs`(ticket)는 10분 안에 ERROR 로그가 있을 때 울립니다. `TargetDown`은 SLI의 원천 지표가 끊겼는지, `ErrorLogs`는 SLO가 못 보는 ERROR를 거칠게 보는 보조 알림입니다.
- **Alertmanager가 없어 통지는 가지 않습니다.** 알림은 `commerce-ops`의 「울리는 알림」 패널에서만 보이므로 page도 사람이 화면을 봐야 압니다([06](06-crosscutting.md) 2절). 온콜 통지 경로는 정하지 않았습니다.

## 4. 오류 예산 정책 `[판단]`

예산 잔량은 `1 − (28일 오류율 ÷ 허용 오류율)`이고, `commerce-ops`의 「SLO 현황 (28일 롤링)」이 SLO마다 보여 줍니다. 그 표의 색(30% 미만 주황, 10% 미만 빨강)에 맞춰 약속합니다. 가장 많이 태운 원인은 같은 화면의 1시간 번레이트와 `commerce-incident`로 찾습니다([화면 읽는 법](../../infra/monitoring/README.md#화면-읽는-법)).

| 잔량 | 상태 | 하는 일 |
|---|---|---|
| 30% 이상 | 정상 | 평소대로 배포하고 기능 작업을 합니다 |
| 30% 미만(주황) | 주의 | 위험한 변경(스키마·잠금 순서·재시도·타임아웃·Kafka 소비 구조)은 되돌리는 방법을 먼저 정하고 배포한 뒤 1시간 번레이트를 봅니다. 가장 많이 태운 원인을 이번 주 안에 확인합니다 |
| 10% 미만(빨강) | 동결 | 위험한 배포와 새 기능 작업을 멈추고, 그 SLO를 가장 많이 태운 원인 1건을 먼저 고칩니다. 그 원인을 고치는 배포와 되돌림만 나갑니다 |
| 0% 이하 | 소진 | 동결을 유지하고, 원인 사후 검토를 쓰고, 목표·임계가 현실에 맞는지 2절을 다시 봅니다 |

- **누가 정하나:** 그 서비스의 담당자입니다. 지금은 저장소 소유자 한 명입니다. 팀이 있다면 동결은 담당자와 온콜 누구나 걸 수 있고, 푸는 것은 담당자가 사유를 적고 정합니다. 기능 일정과 부딪치면 일정 쪽 책임자와 같이 정합니다.
- **언제 푸나:** 원인을 고친 배포가 나가고 1시간 번레이트가 1 아래로 돌아오면 풉니다. 28일 창 때문에 잔량이 10%를 넘기까지 몇 주 걸릴 수 있어 잔량 회복은 해제 조건으로 쓰지 않습니다.
- **강제하는 장치는 없습니다.** 배포를 막는 검사가 없어서 사람이 하루 한 번 `commerce-ops`를 보고 지킵니다.

## 5. 아직 없는 SLO 후보 — 셋

새 SLO는 SLI를 만들 지표가 있고, 사용자가 아픈 지점이며, 운영 목표가 생겼을 때 더합니다. 아래 셋은 그 조건이 모자라 미뤘습니다. 목표 수치는 관측 뒤에 정하므로 적지 않았고, 지표가 이미 있는 순서(display → gateway → 검색 degraded)로 더하는 것이 쉽습니다 `[판단]`.

| 후보 | 제안 SLI | 쓸 지표 | 아직 없는 이유 |
|---|---|---|---|
| `display-request`(전시 읽기) | `GET /api/v1/display/exhibitions/{exhibitionId}` 중 5xx가 아니고 1초 이내. 철회를 낡은 값으로 안 내리려는 의도된 503(`EXHIBITION_UNAVAILABLE`)도 나쁨으로 세어 안전을 위해 쓴 가용성이 예산에 보이게 합니다. 404(`not_visible`)는 좋음입니다. 낡은 카드(`stale`) 비율은 degraded로 따로 봅니다 | `http_server_requests_seconds_*{application="display"}`(1초 버킷 있음), `display_exhibition_responses_total{outcome}` | 운영 목표가 없습니다. 합격선은 k6 임계(`tests/load/display/display.js`)와 [tests/load](../../tests/load/README.md)의 M1~M6뿐이고 노트북 값입니다 |
| `search-request`·`search-degraded`(검색, 폴백률 포함) | 가용성: `GET /api/v1/catalog/search` 중 5xx가 아니고 1초 이내(DB 폴백 응답은 결과를 받으므로 좋음). degraded: `source=DATABASE`(OpenSearch 장애 때 order DB 폴백)이거나 `verified=false`(order 재확인 불가)인 응답의 비율을 별도 SLO로 둬서 폴백이 가용성 뒤에 숨지 않게 합니다 | 가용성은 `http_server_requests_seconds_*{application="catalog"}`. degraded는 **지표가 없습니다**: 두 값은 응답 필드일 뿐 세는 카운터가 catalog에 없습니다(catalog의 사용자 정의 지표는 적체 나이 게이지 둘뿐). 서킷 지표(`opensearch-search`·`order-confirm`)는 타임아웃으로 폴백한 건을 놓쳐 대용으로 부정확합니다 | degraded는 카운터를 만드는 코드 변경이 먼저입니다. 검색은 후보라 가격·재고·결제 판정은 order가 하므로 돈이 걸린 주문보다 사용자 영향이 작습니다 |
| `gateway-availability`(바깥에서 본 가용성) | gateway가 낸 응답 중 5xx(업스트림 502·503·504 포함)가 아닌 비율, 429는 유효에서 뺍니다. 서비스 SLO가 못 보는 업스트림 오류·라우팅 실패를 유일하게 봅니다 | `spring_cloud_gateway_requests_seconds_count{routeId,httpStatusCode}`(`commerce-incident`의 「gateway 입구 (초당, routeId·상태별)」가 이미 씀). 지연은 gateway 설정에 히스토그램 버킷(`slo`)이 없어 지금은 못 잽니다 | ① 같은 장애를 서비스 SLO와 두 번 세어 page가 겹칩니다 ② 429를 빼면 요청 제한 오설정(접속 주소 한 키로 뭉침, 「402·202·429 비율」 패널 설명)을 이 SLO가 못 봅니다 ③ 지연 SLI가 없어 가용성만 됩니다 |

## 6. 정의와 구현 — 어느 SLO가 어느 규칙·화면인가

정의(목표·좋은 사건·정책)는 이 문서가 정본이고, 규칙은 그 정의를 계산하는 구현입니다. 어긋나면 안 되며 SLO를 바꾸면 둘을 같이 고칩니다. 규칙은 `promtool` 시험이 지키지만(`prometheus/tests/slo-test.yml`) 이 문서는 시험이 없어 리뷰로 봅니다.

규칙 이름은 `slo:<무엇>:<창>`이고 창은 `5m`·`30m`·`1h`·`6h`(1분 주기), `3d`(5분 주기), `28d`(15분 주기)입니다. `slo` 라벨은 앱 지표가 아니라 기록 규칙의 `labels`가 붙입니다.

| SLO | 기록 규칙 `slo-recording.yml` | 알림 `slo-alerts.yml` | 대시보드 `grafana/dashboards/` |
|---|---|---|---|
| `order-request` | `slo:good_events:<창>`·`slo:valid_events:<창>` → `slo:error_ratio:<창>`, 예산 `slo:error_budget:ratio` = 0.005 | `SloBurnPage`·`SloBurnTicket` | `ops.json`(`commerce-ops`) 「SLO 현황 (28일 롤링)」, 「요청량 (초당)」, 「5xx 건수와 1초 이내 비율」, 「402·202·429 비율」, 「429 건수 (1시간)」 |
| `coupon-request` | 위와 같음, `slo:error_budget:ratio` = 0.01 | 같음 | `ops.json` 「SLO 현황 (28일 롤링)」, 「요청량 (초당)」, 「5xx 건수와 1초 이내 비율」, 「429 건수 (1시간)」 |
| `coupon-followup` | `slo:fresh_ok:bool`(1분마다 `coupon-command`·`first-come` ≤ 120초) → `slo:error_ratio:<창>`, 예산 0.01 | 같음 | `ops.json` 「SLO 현황 (28일 롤링)」, 「적체 나이」. `incident.json` 「적체 나이」 |
| `notification-fresh` | `slo:fresh_ok:bool`(`order-event`·`notification` ≤ 60초) → `slo:error_ratio:<창>`, 예산 0.01 | 같음 | 위와 같음 |
| `payment-safety` | `slo:fresh_ok:bool`(`payment-recheck` ≤ 180초, `reconcile` ≤ 1800초) → `slo:error_ratio:<창>`, 예산 0.005 | 같음 | 위와 같음 |
| `ranking-fresh` | `slo:fresh_ok:bool`(`popular-snapshot` ≤ 30초) → `slo:error_ratio:<창>`, 예산 0.01 | 같음 | 위와 같음 |

`TargetDown`·`ErrorLogs`는 `slo` 라벨이 없습니다. 「SLO 현황」 표는 SLO마다 목표(1 − 예산), 28일 달성률, 예산 잔량, 1시간 번레이트를 보여 줍니다.

**규칙이 기대하는 라벨.** `application`·`role`은 앱이 아니라 수집 설정(`prometheus.yml`의 `labels`)이 붙입니다. 요청형은 `role=~"api|all"`만 세므로 AWS 수집기도 같은 이름과 값(`api`·`worker`)을 붙여야 하고, 안 붙이면 요청형 SLO가 「데이터 없음」이 됩니다.

**새 SLO를 더할 때 고칠 곳:**

1. 이 문서 2절 표에 먼저 한 줄을 더하고, 5절 후보 표에서는 지웁니다.
2. `slo-recording.yml`: 요청형은 6개 창의 `good_events`·`valid_events`와 `error_budget`, 신선도형은 `slo:fresh_ok:bool`과 `error_budget`을 더합니다(`slo:error_ratio:<창>`은 공용이라 안 더함).
3. `slo-alerts.yml`: 요청형이면 두 알림의 `slo!~"order-request|coupon-request"`에 이름을 더합니다. 안 더하면 신선도형으로 취급돼 요청이 100건 미만이어도 울립니다.
4. `prometheus/tests/slo-test.yml`에 시험을 더하고 `promtool`로 돌립니다([규칙 검증](../../infra/monitoring/README.md#규칙-검증)).
5. `ops.json` 설명문의 「SLO 6개」와 루트 [README](../../README.md)의 개수를 고칩니다.
