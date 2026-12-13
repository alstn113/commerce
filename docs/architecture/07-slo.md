# SLO와 오류 예산

SLO는 정해진 기간 동안 지키려는 서비스 품질 목표입니다. 이 프로젝트의 Prometheus 규칙은 28일 동안 요청 품질 두 가지와 데이터 신선도 네 가지를 계산합니다. 목표는 로컬 검증 기준입니다.

## SLO 정의

| SLO(`slo` 라벨) | 종류 | 목표 28일 | 허용 오류 | 좋은 사건 |
|---|---|---|---|---|
| `order-request` | 요청형 | 99.5% | 0.5% | 주문서·주문·장바구니 API가 1초 이내에 응답하고 5xx가 아닌 경우. 결제 승인 API의 202도 나쁜 사건으로 계산 |
| `coupon-request` | 요청형 | 99% | 1% | 일반 발급·선착순 신청·내 발급 결과·내 쿠폰 목록 API가 1초 이내에 응답하고 5xx가 아닌 경우 |
| `coupon-followup` | 신선도형 | 99% | 1% | 주문에서 보내는 쿠폰 사용 명령(`coupon-command`)의 적체 나이가 120초 이하인 분 |
| `notification-fresh` | 신선도형 | 99% | 1% | `order-event`·`notification` 적체 나이가 각각 60초 이하인 분 |
| `payment-safety` | 신선도형 | 99.5% | 0.5% | `payment-recheck` 180초, `reconcile` 30분 이하인 분 |
| `ranking-fresh` | 신선도형 | 99% | 1% | 랭킹 스냅샷 신선도: `popular-snapshot` 나이가 30초 이하인 분 |

요청형 SLO는 해당 서비스에 도착해 계측된 요청을 대상으로 합니다. 429는 분모에서 빼고 Gateway가 먼저 반환한 오류는 Gateway 지표에서 따로 확인합니다. 선착순 잔여 수량 조회와 접수 뒤 실제 발급까지의 시간도 현재 정의의 범위 밖입니다.

신선도형은 1분마다 판정합니다. 필수 지표를 내는 인스턴스가 하나도 없거나 수집된 값 중 하나라도 임계를 넘으면 그 분은 나쁨으로 셉니다. 개별 인스턴스의 수집 중단은 `TargetDown`으로 확인합니다. 마지막 상품 색인 이벤트의 나이는 변경이 없어도 늘어나므로 진단 패널에서만 봅니다.

`payment-safety`는 진행 중인 결제 재조회와 최근 거래 점검(`ReconcileTransactionsService`)을 봅니다. 종료된 주문에 남은 확인·취소 작업은 `expired_order_payment_recoveries`에서 `next_check_at`이 있는 행으로 확인합니다. 이 중 `missing_checks >= 6`인 행은 담당자가 PG 거래 내역과 대조할 대상입니다. PG에 기록이 없다는 이유만으로 완료 처리하지 않으며, 확인 중에도 자동 조회는 계속합니다.

### 종료 주문과 미처리 쿠폰 해제 확인

주문 DB에서 아래 두 조회를 실행합니다. PG 연결 오류는 미발견 횟수를 늘리지 않으므로 미확인 기간도 봅니다. 첫 조회의 잔액과 시각은 승인된 거래를 마지막으로 조회한 결과입니다. NULL은 아직 확인하지 못했다는 뜻입니다. 현시점의 승인 잔액은 PG에서 확인합니다.

```sql
SELECT r.attempt_id, r.order_id, r.missing_checks, r.observed_balance,
       r.balance_checked_at, c.amount AS requested_cancel_amount,
       a.created_at AS attempt_started_at, r.next_check_at
FROM expired_order_payment_recoveries r
JOIN payment_attempts a ON a.id = r.attempt_id
LEFT JOIN pg_cancel_requests c ON c.idempotency_key = CONCAT('void:', r.attempt_id)
WHERE r.next_check_at IS NOT NULL
ORDER BY a.created_at, r.attempt_id
LIMIT 50;
```

기존 취소 요청 금액과 확인된 양수 잔액이 다르면 같은 결제 시도의 PG 취소 내역을 대조합니다. 자동 조회는 계속됩니다. 미완료 쿠폰 해제는 아래에서 가장 오래된 명령부터 확인합니다. FAILED는 담당자가 원인을 확인할 대상입니다.

```sql
SELECT order_id, usage_id, status, attempts, created_at, last_result
FROM coupon_usage_commands
WHERE command = 'release' AND status IN ('PENDING', 'SENDING', 'FAILED')
ORDER BY created_at, id
LIMIT 50;
```

## 소진 속도 알림

오류 예산은 `1 − 목표`이고, 소진 속도는 관측 오류율을 허용 오류율로 나눈 값입니다.

| 알림 | 심각도 | 조건(번레이트가 모두 넘을 때) | 지속 | 이 속도가 창 동안 이어지면 쓰는 28일 예산 |
|---|---|---|---|---|
| `SloBurnPage` | page | 1시간 > 14.4배 **그리고** 5분 > 14.4배 | 2분, 해소 뒤 10분 더 유지(`keep_firing_for`) | 1시간 × 14.4 → 약 2.1% |
| `SloBurnTicket` | ticket | (6시간 > 6배 **그리고** 30분 > 6배) **또는** (3일 > 1배 **그리고** 6시간 > 1배) | 15분 | 6시간 × 6 → 약 5.4%, 3일 × 1 → 약 10.7% |

같은 SLO의 page가 활성화되면 ticket은 억제됩니다. 요청형은 유효 요청이 비교 창에서 100건 미만이면 알림을 울리지 않습니다. `TargetDown`과 `ErrorLogs`는 별도 규칙입니다. 알림은 Prometheus와 Grafana 화면에서 확인할 수 있습니다.

## 오류 예산 확인

운영 대시보드의 예산 잔량은 30% 미만에서 주황, 10% 미만에서 빨강으로 표시합니다. 같은 화면의 1시간 소진 속도와 장애 대시보드에서 오류와 적체의 원인을 확인합니다.

[모니터링 실행](../../infra/monitoring/README.md) · [기록 규칙](../../infra/monitoring/prometheus/rules/slo-recording.yml) · [알림 규칙](../../infra/monitoring/prometheus/rules/slo-alerts.yml)
