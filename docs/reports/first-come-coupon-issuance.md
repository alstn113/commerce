# 선착순 쿠폰의 비동기 발급과 배치 처리

## 목차

- [동기 발급에서 비동기 접수와 묶음 발급까지](#동기-발급에서-비동기-접수와-묶음-발급까지)
- [접수에서 화면의 발급 결과까지](#접수에서-화면의-발급-결과까지)
- [전달 결과를 확인하지 못한 신청](#전달-결과를-확인하지-못한-신청)
- [Kafka 전달 전 Valkey 기록을 잃었을 때](#kafka-전달-전-valkey-기록을-잃었을-때)
- [한 행사에서 발급을 묶어 커밋한 결과](#한-행사에서-발급을-묶어-커밋한-결과)
  - [Kafka 조회와 DB 커밋의 단위](#kafka-조회와-db-커밋의-단위)
  - [발급 확인 지연과 묶음 크기](#발급-확인-지연과-묶음-크기)
- [Valkey 결과 저장이 멈췄을 때](#valkey-결과-저장이-멈췄을-때)

쿠폰 두 장을 여는 행사에 신청이 동시에 몰린다고 가정한다. 모든 고객의 요청을 DB에서 바로 발급하면, 같은 행사의 남은 수량을 고치는 트랜잭션이 한 행에 모인다. 먼저 들어온 트랜잭션이 끝날 때까지 뒤의 요청과 HTTP 응답도 기다린다. 선착순 경로는 Valkey에서 접수할 신청을 고르고, Kafka로 넘긴 뒤 발급은 별도 워커에 맡긴다.

## 동기 발급에서 비동기 접수와 묶음 발급까지

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    A["동기 발급<br/>쿠폰 DB(MySQL) 커밋 후 응답"] -->|"응답에서 DB 대기 분리"| B["Valkey와 Kafka로 접수<br/>워커에서 한 건씩 커밋"]
    B -->|"Kafka에 발급 대기가 쌓임"| C["같은 행사 요청을 묶어 발급<br/>다중 행 INSERT와 묶음당 커밋"]

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    class A,B,C service
```

로컬 실험의 목표 입력은 **한 행사에 초당 900건을 8초간 보내는 것**이었다. 발급 경로의 병목을 보려고 고객당 한 번씩 신청하고, 쿠폰 수량을 신청 수보다 많이 준비했다. 품절 요청을 빠르게 거르는 효과는 이 부하 비교에서 측정하지 않았다. 동기·비동기 초기 비교에는 초당 100·250·500·900건을 넣었다.

발급 시스템은 행사 한도를 지키고 같은 고객에게 쿠폰을 두 번 발급하지 않아야 한다. 이 조건은 중복 요청과 수량 부족을 만든 별도 실험에서 확인했다. 아래 부하 실험에서는 접수 건수, DB 발급 건수, 화면에 결과가 보인 시간을 각각 셌다. [묶음 발급의 정합성 검증](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-correctness/docs/experiments/coupon-batch-correctness.md#결과)

- **동기 발급과 비동기 접수.** 초당 250건에서 응답 p99는 동기 발급 약 22ms, 비동기 접수 약 13ms였다. DB에서 발급을 확인한 p99는 동기 방식에서 약 83ms였고, 비동기 방식은 느린 회차에서 약 1.2초였다. 접수를 빠르게 알려도 고객이 쿠폰을 받기까지는 워커의 처리가 남는다.
- **초당 900건에서 남은 문제.** 비동기 단건 발급 재실행의 한 회차에서 7,200건을 모두 접수했다. 관측 창과 추가 대기 뒤에도 1,309건은 DB에서 발급을 확인하지 못했다. 이는 그 시점의 미완료 건수다. 같은 900건/초에서 동기와 비동기의 지속 가능한 처리량은 확정하지 못했다.
- **묶음 발급으로 바꾼 지점.** 같은 행사의 카운터와 Kafka 파티션은 그대로 두고, 쿠폰과 결과를 다중 행 INSERT로 쓰며 카운터 갱신과 커밋을 묶음당 한 번으로 줄였다. 별도의 단건·묶음 비교에서는 8초 부하를 각 방식으로 세 번씩 실행했다. 묶음 상한은 50건이었고 두 방식 모두 매번 7,200건을 발급했다. 커밋은 **7,200회에서 약 280회**, 화면 발급 확인 p95의 회차 중앙값은 **27.90초에서 0.96초**로 줄었다. 앞의 미완료 회차는 이 비교에 포함되지 않는다. [단건·묶음 비교 기록](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-load/tests/load/checks/first-come-batch.md#관측-결과)

같은 요청률을 24초간 보내자 발급 확인 p95의 회차 중앙값은 발급을 마친 회차 기준으로 묶음 약 4초, 단건 약 83초였다. 묶음 중 한 회차는 신청 5건이 접수 응답을 받지 못했다. 단건 중 한 회차는 관측 종료까지 발급을 마치지 못했다. 같은 초당 요청 수라도 부하가 오래 이어지면 대기가 쌓였다.

## 접수에서 화면의 발급 결과까지

```mermaid
---
config:
  themeCSS: |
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
    participant API as 쿠폰 API
    participant W as 발급 컨슈머
    participant V as Valkey
    participant K as Kafka
    participant DB as 쿠폰 DB
    C->>API: 쿠폰 받기
    API->>V: 자리 확보와 재발행용 요청 기록
    API->>K: 발급 요청 전송
    K-->>API: 저장 확인
    API-->>C: 202 접수
    K->>W: 발급 요청 전달
    W->>DB: 같은 행사의 신청을 묶어 한도 확인과 발급 커밋
    W->>V: 발급 결과 저장
    W-->>K: 처리한 오프셋 커밋
    C->>API: 행사 화면에서 결과 조회
    API->>V: 저장된 결과 조회
    API-->>C: 발급 완료 또는 최종 거절
```

Valkey는 자리 확보와 재발행용 요청 기록을 한 번에 처리한다. 자리가 없으면 즉시 품절을 응답한다. 자리를 확보한 요청은 Kafka의 저장 확인을 받은 뒤 **202 접수**를 반환한다. 고객 화면은 결과가 생길 때까지 Valkey를 조회한다. 발급이 끝난 뒤 ‘내 쿠폰’에서 확인하는 원본은 DB에 남는다.

발급 워커는 DB에서 행사 한도와 이전 발급 결과를 확인한다. 새 쿠폰과 발급 결과를 함께 저장하고, 커밋 뒤에 화면 조회용 결과를 갱신한다. Valkey가 과거 상태로 돌아가 자리를 더 내줘도 DB는 두 장까지만 발급한다.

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
        bigint user_coupon_id "성공 시 기록"
    }
    user_coupons {
        bigint id PK
        string issue_key UK
    }
```

발급 컨슈머는 쿠폰 종류별 카운터를 잠그고 발급 한도를 확인한다. 같은 종류에 같은 사용자가 다시 신청하면 복합 기본 키로 기존 결과를 찾는다. 발급 성공 시 사용자와 쿠폰 종류로 만든 발급 키에도 유니크 제약을 둔다.

접수와 발급을 나눈 결정에는 두 단계가 있다. Valkey는 자리가 없는 요청을 DB에 보내지 않아 행사 카운터의 잠금 대기를 줄인다. 자리를 받은 고객까지 API에서 DB 발급을 기다리게 하면 통과한 요청이 몰리는 구간은 남는다. Kafka에 요청을 맡기면 API는 접수 결과를 먼저 돌려주고, 워커는 DB가 처리할 수 있는 속도로 발급한다. 그래서 접수 시간과 화면에서 발급을 확인하는 시간은 따로 측정한다.

## 전달 결과를 확인하지 못한 신청

Kafka의 저장 확인을 받지 못하면 고객에게 503을 반환할 수 있다. Kafka가 요청을 받았는지 알 수 없는 상태에서 자리를 바로 돌려주면, 뒤늦게 처리된 신청과 새 신청이 같은 자리를 두고 경쟁할 수 있다. 그래서 자리와 함께 기록한 Valkey Stream 항목을 남겨 복구 워커가 Kafka로 재발행한다. 접수 여부를 확인하지 못했다는 응답을 받은 데모 화면은 같은 신청을 조회하고, 최종 결과가 나오면 안내한다. Kafka가 이미 저장한 요청이라면 두 번 도착할 수 있지만, 발급 워커는 기존 결과를 찾아 쿠폰을 한 장만 발급한다. DB 커밋 뒤 Valkey에 결과를 쓰지 못한 경우에도 Kafka가 요청을 다시 전달한다. 워커는 이미 확정한 결과만 Valkey에 다시 쓴다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    A["Valkey Lua<br/>자리와 발급 요청 동시 기록"] --> B["API가 Kafka에 발행"]
    B -->|"브로커 확인"| C["202 접수<br/>Stream 항목 정리"]
    B -->|"브로커 확인 못 함"| D["503<br/>Stream 항목 유지"]
    D --> E["복구 워커<br/>오래 남은 항목 재발행"]
    E --> F["Kafka 요청 소비"]
    C --> F
    F --> G["쿠폰 DB<br/>행사·고객의 기존 결과 재사용"]

    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    class B,C,D,E,F service
    class A,G infra
```

Stream에 남은 요청은 **Kafka에 전달할 근거**다. 복구 워커가 발행을 확인하면 이 기록을 지운다. 발급 워커는 이미 발급한 고객의 결과를 다시 조회하므로, 최초 발행과 복구 발행이 겹쳐도 쿠폰 DB의 발급 수를 한 번만 변경한다. 기존 검증에서는 최초 발행 누락, 브로커 응답 유실, 발행 뒤 Stream 정리 실패를 따로 재현해 최종 발급이 한 번임을 확인했다. 복구 워커가 다시 보낸 요청은 나중에 접수한 신청보다 늦게 Kafka에 들어갈 수 있다.

행사 화면은 접수 뒤 200–500ms 사이에 첫 결과 조회를 보낸다. 결과가 아직 없으면 조회 간격을 늘리고, 최종 상태가 나오거나 약 30초가 되면 폴링을 멈춘다. 결과 조회를 Valkey에 둔 이유는 고객이 신청한 뒤 여러 번 조회하더라도 그 읽기가 발급 워커가 쓰는 DB 연결과 경쟁하지 않게 하기 위해서다.

## Kafka 전달 전 Valkey 기록을 잃었을 때

복구 워커는 Stream에 남은 신청을 다시 보낸다. Kafka에 전달하기 전에 Valkey의 자리 기록과 Stream을 모두 잃으면 해당 신청을 재발행할 근거도 사라진다. 앞의 검증은 발행 도중 실패해도 Stream 기록이 남은 경우를 다뤘다. 실제 Valkey 장애 조치는 검증하지 않았다.

```mermaid
flowchart LR
    %% 보고서에서 역할 색을 지정함
    V[("Valkey 자리와 Stream 기록 유실")] --> K{"Kafka에 요청이 남아 있는가"}
    K -->|남아 있음| W["워커가 DB 발급 처리"]
    K -->|없음| L["발급 요청 복구 불가"]
    classDef service fill:#dcfce7,color:#14532d,stroke:#16a34a,stroke-width:1.5px
    classDef infra fill:#dbeafe,color:#1e3a8a,stroke:#3b82f6,stroke-width:1.5px
    class V,K infra
    class W service
```

Valkey 기록이 사라진 시점에 Kafka가 요청을 이미 저장했다면 발급은 계속된다. Kafka로 넘기기 전에 기록을 잃으면 복구 워커가 읽을 신청이 없다.

## 한 행사에서 발급을 묶어 커밋한 결과

접수와 발급을 나누면 HTTP 응답은 빨라지지만, 한 행사의 발급 요청은 Kafka 파티션 하나에서 순서대로 처리된다. 기존 워커는 쿠폰 한 장마다 발급 수량을 갱신하고 쿠폰과 결과를 저장한 뒤 커밋했다. 신청 속도가 발급을 앞서면 요청은 Kafka에 쌓인다.

### Kafka 조회와 DB 커밋의 단위

워커는 Kafka에서 받은 같은 행사 요청을 한 트랜잭션에 최대 50건까지 묶는다. **신규 쿠폰과 발급 결과는 각각 다중 행 INSERT로 저장하고, 행사 카운터 갱신과 커밋은 묶음당 한 번씩** 했다. 접수 API와 파티션은 그대로 두고 발급 경로의 DB 작업을 줄인 비교다.

Kafka에서 같은 행사의 신규 신청 120건을 한 번에 받고 발급할 수량도 충분하다고 가정한다. 워커가 **50건, 50건, 20건**으로 잘라 순서대로 처리하면 DB 커밋은 120회에서 3회로 줄어든다. 17건만 받으면 17건을 바로 처리한다. 상한을 채우려고 다음 Kafka 조회까지 기다리는 타이머는 없다.

### 발급 확인 지연과 묶음 크기

앞의 단건·묶음 비교와 별도로, 한 행사에 초당 900건을 8초간 보내며 상한을 10·50·100건으로 바꿔 각각 세 번 다시 측정했다. 9회 모두 7,200건이 접수·발급됐고 관측한 화면은 모두 결과를 받았다.

회차별 측정값의 중앙값을 반올림했다.

- **10건 상한.** 발급 확인 p95 약 **1.9초**, 커밋당 약 **10건**.
- **50건 상한.** 발급 확인 p95 약 **0.9초**, 커밋당 약 **20건**.
- **100건 상한.** 발급 확인 p95 약 **0.5초**, 커밋당 약 **19건**.

**발급 상한은 50건으로 정했다.** 100건에서 화면 p95는 낮았지만, 한 번에 커밋한 양은 50건과 비슷했고 마지막 신청 뒤 DB 발급이 끝날 때까지 두 조건 모두 약 0.5초가 걸렸다. 화면 지표에는 폴링 간격도 들어간다. 묶음 크기의 트레이드오프는 커밋 횟수와 한 번에 롤백하는 요청 수다. 이번 부하에서 커밋을 더 줄인다는 근거가 부족해 롤백 범위를 최대 50건으로 제한했다.

DB 커밋은 10건 상한에서 약 750회, 50건에서 약 360회였다. 한 행사의 요청은 Kafka 파티션 하나에서 처리하므로 발급 수 갱신과 커밋을 더 자주 할수록 다음 요청이 그 작업을 기다린다. 화면까지의 시간에는 워커 대기, Valkey 결과 쓰기, 다음 폴링까지의 시간도 포함된다. [묶음 상한 선택 근거](../adr/0003-first-come-coupon-loss.md#발급-묶음-상한)

같은 50건 상한에서도 앞의 단건·묶음 비교에서는 약 280회, 이 비교에서는 약 360회 커밋했다. 실제 묶음 크기는 Kafka에서 한 번에 읽어 온 요청 수에 따라 달라진다. 두 실험의 커밋 횟수가 달라진 원인은 따로 확인하지 않았다.

MySQL CPU 한도의 영향도 따로 확인했다. 10건 상한을 유지하고 CPU 한도만 1.5코어에서 3코어로 높인 두 회차에서 화면 p95는 1.21초와 1.80초로, 기존 10건 회차의 범위 안에 있었다. 이 비교에서 CPU 포화가 발급 대기의 원인이었다는 근거는 확인하지 못했다.

이 실험들은 로컬에서 행사 하나를 대상으로 했다. 화면 조회는 일부 고객의 요청을 표본으로 삼았다. 운영 환경의 최대 처리량은 측정하지 않았다.

- 묶음 발급 정합성 · [GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/coupon-batch-correctness) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-correctness/docs/experiments/coupon-batch-correctness.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-correctness/docs/experiments/coupon-batch-correctness.md#%EA%B2%B0%EA%B3%BC)
- 단건·묶음 부하 비교 · [GitHub 실험 브랜치](https://github.com/alstn113/commerce/tree/experiment/coupon-batch-load) · [재현 방법](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-load/tests/load/checks/first-come-batch.md#%EC%8B%A4%ED%96%89) · [실행 결과](https://github.com/alstn113/commerce/blob/experiment/coupon-batch-load/tests/load/checks/first-come-batch.md#%EA%B4%80%EC%B8%A1-%EA%B2%B0%EA%B3%BC)

## Valkey 결과 저장이 멈췄을 때

Kafka에서 한 번에 받은 120건 중 첫 50건을 DB에 저장한 직후 Valkey 결과 쓰기가 실패했다고 가정한다. 고객 50명은 내 쿠폰함에서 쿠폰을 찾을 수 있지만, 행사 화면에는 아직 결과가 없을 수 있다. 쿠폰 DB에는 최대 50건씩 커밋하고, Kafka 오프셋은 한 번에 받은 요청을 모두 처리한 뒤 넘긴다. Valkey 쓰기에 실패하면 받아 온 요청 묶음을 다시 처리한다. 첫 50건은 DB에 저장한 결과를 그대로 읽어 Valkey에 쓰므로 중복 발급되지 않는다. 그동안 나머지 70건은 DB 처리에 들어가지 못한다. 일회성 쓰기 실패를 재현했을 때는 결과가 다시 반영됐고 발급 건수는 늘지 않았다.

현재는 DB에 커밋한 결과를 Kafka 재시도로 Valkey에 다시 써서 별도의 재시도 작업을 저장하지 않는다. 그만큼 Valkey 쓰기가 멈추면 같은 파티션의 뒤 요청도 DB 발급을 기다린다. 이미 접수된 요청의 발급까지 밀리는 시간을 허용하기 어렵다면, 발급 결과와 화면 반영 작업을 같은 DB 트랜잭션에 기록하고 별도 워커로 Valkey를 갱신할 수 있다. 이 경우 DB 발급은 이어지고, 화면 반영의 재시도와 적체를 따로 관리해야 한다.

이 글의 끝은 고객에게 **쓸 수 있는 쿠폰이 생긴 시점**이다. 고객이 그 쿠폰을 주문에서 선택한 뒤 결제 시도에 예약하고, 결제 결과에 따라 확정하거나 해제하는 과정은 [쿠폰을 쓴 주문의 결제와 보상](order-payment-and-compensation.md)에서 이어진다.

**측정한 값**은 접수 HTTP p99, 화면 발급 확인 p95, 접수·발급 건수, Kafka lag, 마지막 신청 이후 발급 완료 시간, DB 커밋 횟수다. 접수 지연이 낮아도 발급이 밀릴 수 있으므로 운영에서는 가장 오래 기다린 접수의 경과 시간과 초당 발급 완료 건수도 함께 본다.
