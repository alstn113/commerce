# 08. 운영 관측: 무엇을 측정하고 기록할까

> **결론** 주문·결제 결과와 쿠폰 발급처럼 고객이 기다리는 단계는 성공률과 완료 시간으로 봅니다. 커넥션 풀, CPU, 쿼리 로그는 같은 시간대에 원인을 찾는 데 씁니다. 지금은 로컬 앱 지표를 수집하며, AWS 관측 항목은 배포를 가정한 계획입니다.

[아키텍처 안내](README.md) · [SLO와 오류 예산](07-slo.md) · [모니터링 실행 안내](../../infra/monitoring/README.md)

## 1. 고객이 겪는 문제와 서버가 겪는 문제

주문 요청 성공률과 제한 시간 안에 끝난 비율은 **SLI**입니다. 예를 들어 그 비율을 28일 동안 99.5% 이상으로 유지한다는 기준은 **SLO**입니다. **SLA**는 외부 고객과 맺는 협약이며, 이 프로젝트에는 없습니다. CPU나 DB 커넥션 획득 시간은 보통 진단 지표입니다. CPU가 높더라도 고객 오류나 처리 지연이 없으면 같은 긴급도로 대응할 이유가 줄어듭니다. 디스크가 거의 찼거나 복제가 끊기는 등 곧 장애로 이어지는 포화는 별도 알림을 둘 수 있습니다. [Google SRE 모니터링의 네 가지 신호](https://sre.google/sre-book/monitoring-distributed-systems/) · [Google SRE의 SLO 설계](https://sre.google/workbook/implementing-slos/)

현재 규칙은 **주문·쿠폰 HTTP 요청 2개와 쿠폰 후속 처리·알림·결제 안전망·랭킹 신선도 4개**를 28일 창으로 봅니다. 보완할 관측 경계는 다음과 같습니다.

- **입구와 서비스의 분모**. 서비스에 들어오기 전에 ALB나 gateway에서 끊긴 요청은 해당 서비스 SLO에 들어오지 않습니다. gateway의 429는 정상적인 제한과 잘못된 설정으로 고객이 막힌 상황을 가려야 하므로, 라우트별 건수와 비율을 별도로 봅니다. 요청이 거의 없는 구간과 수집이 끊긴 구간도 구별합니다.
- **응답과 최종 결과**. 선착순 쿠폰의 202는 접수입니다. 접수에서 발급까지 걸린 시간과 오래 멈춘 신청을 따로 봐야 합니다. 결제 확인 중 202도 최종 실패와 분리합니다. 승인·취소 결과가 확정되기까지의 시간과 수동 확인 건수로 복구가 밀리는지 확인합니다.
- **속도와 정합성**. 초과 발급, 중복 승인, PG와 주문 DB의 금액 불일치는 평균 지연에 드러나지 않습니다. 결과 불변식 위반과 복구·대사 미결 건수는 별도 집계합니다. 로그 한 줄이 아니라 주문·결제 시도·쿠폰 발급의 DB 기록과 외부 자료가 판단 근거입니다.

## 2. 지금 저장소에서 확인되는 관측 범위

| 계층 | 코드와 대시보드에서 확인한 것 | 추가로 확인할 것 |
| --- | --- | --- |
| 공용 | Prometheus가 7개 서비스의 Actuator 지표를 15초마다 수집. Grafana 운영·장애 대시보드에 HTTP 요청, JVM·GC·CPU, Tomcat, 서킷·동시 실행 제한, Hikari 대기·타임아웃, Kafka 소비 지연을 표시 | 앱 지표는 태스크·저장소의 엔진 상태를 직접 설명하지 않습니다. 로컬 Compose에 인프라 exporter, 로그 수집기, 추적 수신기 및 알림 전송용 Alertmanager는 없습니다. |
| DB 커넥션 풀 | 사용 중·최대·대기 연결 수와 획득 실패를 표시. 획득 시간과 점유 시간은 5분 평균을 표시 | 평균에 숨는 지연을 보려면 필요한 풀에 획득·점유 히스토그램을 추가해 p95/p99 확인. 성공한 획득만 빨라 보일 수 있어 타임아웃도 같은 패널에서 봅니다. |
| 주문·결제 | 쿠폰 명령과 주문 이벤트 적체, 결제 재조회·거래 대사 진행 시점, 주문과 결제 API 요청 | SKU 잠금 대기와 트랜잭션 길이, PG 승인·조회·취소별 응답, 수동 확인 건수·최고 나이, 거래 불일치와 정산 자료 미도착을 분리. 재조회 적체가 0이어도 수동 확인 건은 남을 수 있습니다. |
| 쿠폰 | 일반 발급·선착순 접수·목록 HTTP 요청, 선착순 발급 소비자 Kafka lag | 접수·매진·발행 확인 실패 비율, 접수 → 발급과 발급 → 화면 표시 시간, 발급량·상태 조회량을 각각 측정. Valkey 판정, Kafka 발행·소비, DB 발급 기록을 구별합니다. |
| 검색·랭킹 | 랭킹 스냅샷 나이. 마지막 상품 색인 이벤트의 나이는 진단 패널에 표시 | 검색 폴백률과 원본 확인 실패의 명시적 카운터, 변경 → 검색 반영 지연 또는 합성 점검. 조용한 시간에 마지막 이벤트가 오래됐다는 이유로 적체라고 보지 않습니다. 랭킹은 Lua·정기 합산·재구축을 나눠 봅니다. |
| 알림 | 주문 이벤트 발행과 알림 처리의 미처리 나이 | 인앱 알림 생성, 업체 접수, 최종 전달 결과를 분리합니다. 발송 작업의 `UNKNOWN`과 발송 실패를 각각 확인합니다. |
| 전시 | 응답 결과, 캐시 적중·실패, 카드 나이, 조립 대기와 주문 조회 결과를 앱 지표로 노출 | 품절 표시 생략·오래된 카드·조회 중단의 비율, 편집·철회 반영 시간. 상품·기획전 ID는 지표 라벨로 사용하지 않습니다. |
| 사용자·gateway | 사용자 서비스 HTTP 지표와 gateway 라우트·상태별 요청량 | 로그인·JWKS 장애와 인증 거절을 구분. gateway 라우트별 지연 분포 및 외부에서 보는 주문 경로를 우선 확인합니다. |

확인한 곳은 [Prometheus 수집 설정](../../infra/monitoring/prometheus/prometheus.yml), [SLO 규칙](../../infra/monitoring/prometheus/rules/slo-recording.yml), [Grafana 장애 대시보드](../../infra/monitoring/grafana/dashboards/incident.json), 각 서비스의 `*MeterBinder.kt`입니다.

## 3. AWS에서 운영한다면 어디서 수집할까

[AWS 배포 초안](05-deployment-aws.md)은 **ALB → gateway → ECS Fargate**, 데이터 계층은 **Aurora MySQL·MSK·ElastiCache·OpenSearch Service**입니다. 애플리케이션 지표는 Actuator·Micrometer와 Prometheus 규칙을 재사용하고, 관리형 인프라 지표는 CloudWatch에서 봅니다. 실험을 시작할 때는 같은 지표를 두 경로로 보내기보다 수집원마다 역할을 정합니다.

| 관측 지점 | 우선 볼 것과 이유 | 상세 기록 |
| --- | --- | --- |
| ALB | `HTTPCode_ELB_5XX_Count`와 `HTTPCode_Target_5XX_Count`, `TargetConnectionErrorCount`, 정상 타깃 수, `TargetResponseTime` 분포. ALB가 낸 실패와 타깃이 낸 실패를 가릅니다. | Access log를 S3에 남겨 `elb_status_code`·`target_status_code`·`error_reason`과 요청 처리 단계별 시간을 확인합니다. `target_processing_time`은 타깃이 응답 헤더를 보내기 시작할 때까지이며 브라우저 전체 대기와는 범위가 다릅니다. ALB 액세스 로그는 best effort이므로 정확한 요청 분모는 지표를 씁니다. [AWS ALB 지표](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-cloudwatch-metrics.html) · [AWS ALB 접근 로그](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-access-logs.html) |
| ECS Fargate | 서비스와 태스크별 CPU·메모리, 실행/희망 태스크 수, 재시작과 종료 원인. 서비스 평균으로 특정 태스크나 가용 영역의 쏠림이 가려질 수 있습니다. | Container Insights로 태스크 단위를 보고, 같은 시각의 앱 GC·스레드·풀 지표와 대조합니다. 코드 버전과 배포 시각을 그래프에 표시합니다. [AWS ECS Container Insights](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/cloudwatch-container-insights.html) |
| Aurora MySQL | DB load의 CPU·잠금·I/O 대기, 상위 SQL, 연결 수·I/O 지연과 복제 지연. 여러 서비스가 Writer를 공유하는 배포안에서는 스키마와 쿼리 유형까지 확인합니다. | CloudWatch Database Insights의 대기별 DB load와 쿼리 집계부터 봅니다. 개별 실행을 볼 때 Aurora의 `slow_query_log`, `long_query_time`, `log_output=FILE`과 CloudWatch Logs 내보내기를 설정합니다. 짧은 고빈도 SQL은 digest 집계, 현재 행 잠금은 `performance_schema.data_lock_waits`로 확인합니다. [AWS Database Insights](https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/Database-Insights.html) · [Aurora 느린 SQL](https://docs.aws.amazon.com/AmazonRDS/latest/AuroraUserGuide/USER_DatabaseInsights.SlowSQL.html) · [MySQL 행 잠금 대기](https://dev.mysql.com/doc/refman/8.4/en/performance-schema-data-lock-waits-table.html) · [MySQL SQL digest](https://dev.mysql.com/doc/refman/8.4/en/performance-schema-statement-digests.html) |
| MSK | 토픽·그룹별 offset lag, 가능하면 time lag, 브로커 CPU·디스크·복제 상태와 생산 실패. 한 파티션만 밀리는지 확인합니다. | 리밸런스, 소비 처리 시간과 재시도·DLT, 앱 DB의 미처리 나이를 대조합니다. MSK lag가 누락될 수 있는 상태가 있고, offset 수와 소진 예상 시간은 고객의 처리 완료 시간과 단위가 다릅니다. [AWS MSK consumer lag](https://docs.aws.amazon.com/msk/latest/developerguide/consumer-lag.html) · [AWS MSK 브로커 지표](https://docs.aws.amazon.com/msk/latest/developerguide/metrics-details.html) |
| ElastiCache | 노드별 `EngineCPUUtilization`과 호스트 CPU, 메모리·eviction·연결·복제 지연. 쿠폰·요청 제한, 랭킹, 전시를 용도별로 봅니다. | 노드형 배포에서 Slow Log와 Engine Log를 비교합니다. 랭킹은 판매 이벤트율과 시간대별 상품 수를 각각 늘리고, 같은 부하에서 재구축이 겹치는 판을 비교합니다. Lua·정기 합산의 엔진 실행 시간, 앱 왕복 시간, Kafka lag, 인기 API p99와 스냅샷 나이를 같은 시간대에 봅니다. [AWS ElastiCache 지표](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/CacheMetrics.WhichShouldIMonitor.html) · [AWS ElastiCache 로그](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/Log_Delivery.html) |
| OpenSearch | 검색·색인 지연과 요청량, `JVMMemoryPressure`, 빈 디스크, 검색·쓰기 작업 거절, 클러스터 상태. 재색인 전후를 구분합니다. | 색인 지연과 MySQL 폴백 응답을 같이 보면 외부에선 검색이 계속 되는 동안 DB 부하가 늘어난 상황을 찾을 수 있습니다. [AWS OpenSearch CloudWatch 지표](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/managedomains-cloudwatchmetrics.html) |
| PG·외부 알림 | PG는 승인·조회·취소별 성공률·지연·결과 미확정 비율을 봅니다. 외부 알림은 업체 접수·제한·실패와 전달 결과를 봅니다. | 공급자 요청 추적 ID와 내부 결제 시도 ID를 권한이 제한된 운영 기록에서 연결합니다. SES를 쓴다면 전달·반송 이벤트는 별도로 설정합니다. [AWS SES 이벤트 지표](https://docs.aws.amazon.com/ses/latest/dg/event-publishing-retrieving-cloudwatch.html) |

## 4. 주문이 느릴 때 실제로 보는 순서

1. **어디서 느려졌나**. 같은 5분 구간에서 외부 요청 수, ALB의 5xx·타깃 시간, gateway와 주문 API의 지연을 봅니다. 처리하지 못한 요청과 처리했지만 오래 걸린 요청을 분리합니다.
2. **풀을 기다렸나, 빌린 뒤 오래 썼나**. Hikari의 획득 시간·대기 수와 점유 시간을 같이 봅니다. 획득만 늦어졌다면 이미 풀에서 빠져나간 연결이 어디에 쓰이는지 봅니다. 점유 시간도 늘었다면 JDBC 실행·트랜잭션 구간을 확인합니다. 점유에는 여러 쿼리와 애플리케이션 작업이 포함될 수 있습니다.
3. **DB가 무엇을 기다렸나**. 상위 SQL과 DB load를 잠금·I/O·CPU별로 봅니다. 특정 SKU 행 뒤에 요청이 모인다면 잠금을 쥔 트랜잭션과 실행 계획부터 확인합니다. 느린 SQL 로그가 비어도 풀 대기나 짧고 빈번한 SQL은 병목일 수 있습니다. 이 근거 없이 풀을 늘리면 Writer로 더 많은 대기 작업을 밀어 넣을 수 있습니다.
4. **고객 결과와 후속 처리도 회복됐나**. 주문 응답이 돌아와도 결제 미확정·쿠폰·알림 적체가 남을 수 있습니다. 오류율과 가장 오래된 미처리 항목의 나이가 내려가는지 확인합니다.

## 5. 지표·로그·트레이스와 실험 결과에 남길 것

- **지표는 분포와 결과를 기록합니다.** HTTP는 메서드·정규화한 라우트·상태, 워커는 작업 종류·결과처럼 값의 범위가 작은 라벨을 씁니다. 주문 ID·고객 ID·원본 URL은 라벨에서 뺍니다. p99는 인스턴스별 p99를 평균 내지 않고 공통 버킷을 합산해 계산합니다. 저부하에서는 표본 수를 함께 봅니다. [Prometheus 히스토그램](https://prometheus.io/docs/practices/histograms/)
- **로그는 원인을 좁힐 정보를 남깁니다.** UTC 시각, 서비스·버전·태스크, 라우트, 처리 결과, 소요 시간, `trace_id`를 공통 필드로 둡니다. 외부 결과 미확정·대사 불일치·최종 실패 같은 상태 변화에 필요한 내부 식별자만 더합니다. ALB 로그에도 IP·URL 등이 남으므로 접근권한과 보존 기간을 정하고, 앱 로그·트레이스에 토큰이나 결제·알림 원문을 싣지 않습니다.
- **OpenTelemetry Java agent는 추적부터 붙이는 안이 적합합니다.** HTTP·JDBC·Kafka의 계측과 컨텍스트 전파는 실제 쓰는 라이브러리에서 확인한 뒤 Collector로 보냅니다. 기존 Micrometer·Prometheus가 지표를 계속 수집할 때는 agent의 지표·로그 export를 끕니다. DB 커넥션 풀과 Aurora 잠금, 결제 결과 확정, 쿠폰 발급 완료는 해당 관측원이나 업무 계측이 필요합니다. 오류·지연 트레이스를 더 보존하려면 샘플링 방식을 별도로 결정하고, 샘플된 트레이스는 SLI 분모로 쓰지 않습니다. [OpenTelemetry Java 계측 범위](https://opentelemetry.io/docs/zero-code/java/agent/supported-libraries/) · [OpenTelemetry 샘플링](https://opentelemetry.io/docs/concepts/sampling/)
- **부하 시험 결과에는 재현 조건을 같이 남깁니다.** 커밋·설정과 리소스, 데이터 크기·SKU 쏠림, 캐시 준비 여부, 입력 요청률·실제 완료 건수·누락률, 시험 구간과 표본 수, p50/p95/p99, DB 풀·잠금·브로커 지연, 최종 정합성 검사를 기록합니다. 장애 실험에는 중단과 복구 시각, 최대 적체 나이와 다시 정상 범위로 돌아온 시간도 붙입니다.

## 6. 결제 장애에서 한 건을 확인하는 순서

1. 주문·결제 담당자는 gateway의 승인 경로 `504`와 주문 서버의 `202`·`503`을 같은 시간대로 확인합니다. 승인 요청의 결과를 모르는 고객은 기존 주문으로 안내합니다. 주문 서버가 응답하지 못한 구간은 gateway 지표에도 나타납니다.
2. 주문 상태와 결제 시도를 대조합니다. 진행 중인 주문은 결제 재조회, 만료된 주문은 종료 주문 재조회 작업을 확인합니다. 쿠폰이 계속 묶이면 주문의 쿠폰 명령과 쿠폰 서비스의 사용 기록을 `usageId`로 비교합니다.
3. PG에서 환불했는데 내부 부분 취소가 반영되지 않았다면 거래 대사에 차이가 나타납니다. 결제 운영 담당자가 저장된 취소 품목과 PG 거래를 확인합니다. 같은 키로 고객이 재시도하는 경로는 구현돼 있습니다. 고객이 돌아오지 않은 건은 운영 확인 대상으로 남습니다.
4. 고객센터에는 주문 종료 여부와 PG 취소 확인 여부를 각각 전달합니다. 재무는 PG의 정산명세를 내부 거래와 비교하고, 실제 운영에서 지급액·실입금을 별도로 확인합니다.

[결제 복구 흐름과 재현 시험](../adr/0002-payment-result-unknown.md) · [대시보드 실행 안내](../../infra/monitoring/README.md)

## 7. 어떤 순서로 보강할까

1. **기존 지표로 한 건을 끝까지 확인합니다.** 주문·쿠폰에서 앱 지연과 Hikari 획득·점유·대기를 한 화면에 맞추고, 실험 DB에서 SQL digest와 잠금 대기를 대조합니다. 평균으로 놓치는 경우부터 풀 지연 히스토그램을 추가합니다.
2. **완료 시점을 직접 잽니다.** 쿠폰 접수 → 실제 발급, 결제 확인 중 → 최종 판정, 주문 이벤트 → 인앱 알림 생성의 시간과 미결 건을 먼저 확보합니다. 이후 검색 폴백·전시 기능 저하·랭킹 합산 비용을 보강합니다. 기존 SLO에 새 목표를 더할지는 관측 뒤 결정합니다.
3. **AWS에 올릴 때 바깥에서 확인합니다.** ALB·ECS·데이터 계층 지표에 배포 시각을 연결하고, 실제 결제를 일으키지 않는 합성 요청으로 트래픽이 적을 때도 외부 경로를 확인합니다. SLO 소진 알림은 현재 Prometheus 규칙을 재사용하고, 실제 통지 경로와 담당자를 지정해 발송을 검증합니다. [Google SRE 소진 속도 알림](https://sre.google/workbook/alerting-on-slos/)
