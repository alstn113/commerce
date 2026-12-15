# 선착순 쿠폰의 비동기 발급과 배치 처리

## 목차

- [문제](#문제)
- [동기 발급에서 배치 발급까지](#동기-발급에서-배치-발급까지)
- [접수와 발급의 흐름](#접수와-발급의-흐름)
- [배치 크기를 50건으로 정한 이유](#배치-크기를-50건으로-정한-이유)
- [장애가 났을 때](#장애가-났을-때)
- [관련 자료](#관련-자료)

## 문제

7,300장 한정 선착순 쿠폰에 8초 동안 7,200건(초당 900건)이 몰리는 상황을 가정했다. 신청마다 DB에서 바로 발급하면 모든 요청이 같은 행사의 발급 수 행을 잠그려고 줄을 선다. 앞 트랜잭션이 끝나야 다음 요청이 진행되므로 성공 응답 p99가 **19.3초**까지 늘었고, 일부 요청은 타임아웃으로 실패했다.

## 동기 발급에서 배치 발급까지

발급 방식을 세 단계로 바꿨다. 수치는 같은 부하를 세 번씩 보낸 결과의 중앙값이다.

| 방식 | 하는 일 | 응답 p99 | DB 발급 확인 p95 | DB 커밋 |
|---|---|---|---|---|
| 동기 발급 | 요청마다 발급 수 행을 잠그고 발급·커밋한 뒤 응답 | 19.3초 | 18.6초 | 7,200회 |
| 비동기 단건 | Valkey에서 자리를 잡고 Kafka가 요청을 저장하면 바로 202 접수. 워커가 한 건씩 발급 | 57ms | 28.0초 | 7,200회 |
| 비동기 배치 | 접수는 같고, 워커가 같은 행사 요청을 최대 50건씩 한 배치로 발급 | 94ms | **0.94초** | **185회** |

- 접수와 발급을 나누자 응답은 DB를 기다리지 않게 됐다(p99 0.1초 미만).
- 그러나 워커가 한 건씩 커밋하는 동안 발급 대기가 쌓여, 신청부터 실제 발급까지 p95가 28초로 늘었다.
- 배치 발급으로 커밋 횟수를 줄이자 이 시간이 0.94초로 약 97% 줄었다.

세 방식 모두 7,200건을 모두 발급했고, 중복 발급과 한도 초과 발급은 없었다.

## 접수와 발급의 흐름

```mermaid
---
config:
  themeCSS: |
    .activation0 { fill: #bbf7d0 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    line.actor-line { stroke: #94a3b8; stroke-width: 1px; opacity: 0.7; }
    rect.labelBox, rect.note { fill: rgba(100,116,139,0.10); stroke: #94a3b8; }
    rect.note { filter: none; }
    .loopLine { stroke: #94a3b8; }
    text.actor, text.actor tspan { fill: #1e293b !important; }
    rect.actor[name="C"] { fill: #ffedd5 !important; stroke: #ea580c !important; stroke-width: 1.5px; }
    rect.actor[name="API"], rect.actor[name="W"] { fill: #dcfce7 !important; stroke: #16a34a !important; stroke-width: 1.5px; }
    rect.actor[name="V"], rect.actor[name="K"], rect.actor[name="DB"] { fill: #dbeafe !important; stroke: #3b82f6 !important; stroke-width: 1.5px; }
---
sequenceDiagram
    participant C as 고객
    participant API as coupon-service<br/>접수 API
    participant W as coupon-service<br/>발급 워커
    participant V as Valkey
    participant K as Kafka
    participant DB as coupon-db
    C->>API: 쿠폰 받기
    API->>V: 자리 확보와 재발행용 요청 기록
    API->>K: 발급 요청 전송
    K-->>API: 저장 확인
    API-->>C: 202 접수
    K->>W: 발급 요청 전달
    activate W
    W->>DB: 같은 행사의 신청을 묶어 한도 확인과 발급
    DB-->>W: 커밋
    deactivate W
    W->>V: 발급 결과 저장
    C->>API: 행사 화면에서 결과 조회
    API->>V: 저장된 결과 조회
    API-->>C: 발급 완료 또는 최종 거절
```

1. Valkey가 자리 확보와 요청 기록을 한 번에 처리한다. 자리가 없으면 바로 품절을 알린다.
2. Kafka가 요청을 저장했다고 확인하면 202로 접수를 알린다. 이때는 아직 쿠폰이 없을 수 있다.
3. 발급 워커가 같은 행사의 요청을 배치로 모아 DB에서 한도를 확인하고 발급한다. 결과는 Valkey에 저장해 행사 화면이 조회한다.

**최종 발급 수는 Valkey가 아니라 DB가 정한다.** 워커는 행사별 발급 수 행을 잠그고 DB의 한도로 다시 판정한다. 같은 고객의 재신청은 (행사, 고객) 기본 키로 기존 결과를 돌려주고, 발급된 쿠폰에도 유니크 키를 둬 중복 발급을 막는다.

```mermaid
erDiagram
    direction LR
    coupon_templates ||..|| coupon_issuance_counters : "쿠폰 종류별 발급 수"
    coupon_templates ||..o{ first_come_issue_results : "사용자별 결과"
    first_come_issue_results o|..o| user_coupons : "성공 시 발급 쿠폰 연결"
    coupon_templates {
        bigint id PK
        int max_issue_count "발급 한도"
    }
    coupon_issuance_counters {
        bigint template_id PK
        int issued_count "발급 수"
    }
    first_come_issue_results {
        bigint template_id PK "복합 기본 키"
        bigint user_id PK "복합 기본 키"
        string status "ISSUED 또는 REJECTED"
        bigint user_coupon_id "성공 시 기록"
    }
    user_coupons {
        bigint id PK
        string issue_key UK
    }
```

## 배치 크기를 50건으로 정한 이유

워커는 Kafka에서 한 번에 읽은 요청을 50건씩 끊어 행사마다 한 트랜잭션으로 처리한다. 쿠폰과 결과는 다중 행 INSERT로 쓰고, 발급 수 갱신과 커밋은 배치당 한 번이다. 50건을 채우려고 기다리지는 않는다.

상한을 10·50·100건으로 바꿔 비교했을 때 100건은 50건보다 조금 빨랐지만 커밋당 실제 발급량은 비슷했다. 상한을 올리면 실패할 때 함께 롤백되는 요청만 늘어나므로 50건으로 정했다.

## 장애가 났을 때

- **Kafka 저장 확인을 받지 못한 경우:** 요청은 저장됐을 수도 있으므로 자리를 돌려주지 않는다. Valkey에 남긴 요청 기록을 복구 워커가 10초 뒤 다시 발행한다. 최초 발행과 재발행이 겹쳐도 워커가 기존 결과를 재사용해 쿠폰은 한 장만 발급된다.
- **Valkey에 닿지 못하는 경우:** 자리를 잡을 수 없으므로 새 신청을 503으로 거절한다. 이미 202를 받은 신청은 Kafka에 있어서 발급이 계속된다.
- **Valkey가 기록을 잃거나 과거 값으로 돌아간 경우:** 한도보다 많이 접수되더라도 DB 한도만큼만 발급하고 나머지는 거절로 남긴다.
- **발급 결과를 Valkey에 쓰지 못한 경우:** Kafka 오프셋을 커밋하지 않았으므로 워커가 같은 요청을 다시 받아 DB의 결과로 Valkey를 채운다. 쿠폰이 더 발급되지는 않는다.

## 관련 자료

- [주문·결제의 분산 트랜잭션과 보상 처리](order-payment-and-compensation.md)
