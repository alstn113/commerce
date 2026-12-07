# 01. 컨텍스트: 누구와 통신하나

[← 아키텍처 안내](README.md) · [다음: 02 컨테이너 →](02-containers.md)

구매자와 관리자는 gateway(8000)를 통해 쇼핑과 운영 기능을 이용합니다. 로컬에서는 결제대행사(PG)와 알림톡 발송 서비스의 HTTP 계약을 모의 서버로 재현합니다.

## 1. 시스템 바깥 — 사람 둘, 외부 둘

```mermaid
flowchart LR
    buyer(["구매자"])
    admin(["관리자"])
    subgraph sys["commerce"]
        gw["gateway :8000<br/>유일한 입구"]
        svc["서비스 6개<br/>order · notification …"]
    end
    pg["결제대행사(PG)<br/>(로컬 모의 서버)"]:::ext
    vendor["알림 발송 서비스<br/>(로컬 모의 서버)"]:::ext

    buyer -->|"JWT"| gw
    admin -->|"JWT(ADMIN)"| gw
    gw --> svc
    svc -->|"승인·조회·취소"| pg
    pg -.->|"웹훅"| gw
    svc -->|"발송"| vendor

    classDef ext stroke-dasharray: 4 3
```

결제 결과를 알리는 웹훅은 gateway의 `POST /api/v1/webhooks/toss`를 거쳐 order에 도착합니다. notification은 주문 이벤트를 받아 인앱 알림을 저장하고 외부 발송을 요청합니다. 데모는 모의 알림톡으로 보내고 배포 프로필은 가입 이메일 주소로 SES에 발송을 요청합니다.

## 2. 바깥과 주고받는 것 — 구매자·관리자·PG·업체

| 누가 | 무엇을 | 어디로 들어오나 | 언제·조건 | 왜(근거) |
|---|---|---|---|---|
| 구매자 | 가입·로그인, 상품 검색·조회, 장바구니·주문·결제·취소, 쿠폰 발급·선착순 응모, 인기 순위·전시 조회, 내 알림 | gateway → 각 서비스 | `Authorization: Bearer <JWT>`. 상품 조회·검색·인기·전시 조회·가입·로그인은 토큰 없이 | [인증](../../.claude/rules/architecture-edge.md#인증) |
| 관리자 | 상품·SKU 등록·수정·삭제, 쿠폰 템플릿 생성, 전시 편집·공개·철회 | gateway → order·coupon·display | JWT `roles`에 `ADMIN`. user DB의 `users.role`을 바꿔 만들고, 로컬(`local` 프로필)에서는 user가 기동 때 `admin@commerce.local` 계정을 만듦 | 같은 문서 |
| 결제대행사(PG) | 승인(confirm)·조회·취소·거래·정산 대조에 답하고, 결과를 웹훅으로 알림 | order → PG, PG → gateway → order | 로컬 데모는 루프백 HTTP 모의 서버를 사용합니다. [실제 API 계약·한도·재시도](../payment-provider.md) | [ADR 0002](../adr/0002-payment-result-unknown.md) |
| 알림 발송 서비스 | 결제·취소 알림 접수 | notification → 알림 발송 서비스 | 429를 받으면 백오프합니다. 모의 알림톡에서 접수 응답이 불명확하면 같은 키로 결과를 조회합니다. [외부 알림 계약](../notification-provider.md) | [외부 호출 장애 처리](../../.claude/rules/architecture.md#외부-호출-장애-처리) |

토스는 웹훅에 서명 헤더를 붙이지만 지금은 검증하지 않고, 본문을 믿지 않고 우리 결제 시도가 있을 때만 PG에 다시 조회해 반영합니다.

## 3. 사업 관점 — SKU로 팔고, 몰리는 곳은 네 군데

| 항목 | 내용 |
|---|---|
| 무엇을 파나 | 같은 상품이라도 색상·크기가 다르면 다른 SKU입니다. 장바구니 수량, 주문 단가와 재고는 SKU별로 관리합니다. |
| 돈이 오가는 길 | 장바구니에서 주문서를 열면 선택한 품목·단가·수량을 저장합니다. 결제하기를 누르면 주문을 생성하고 SKU 재고를 차감합니다. 선택한 쿠폰은 승인 전에 예약하고 승인 뒤에 확정합니다. [결제·취소 흐름](03-runtime.md) |
| 어디서 몰리나 | ① 인기 상품 하나에 주문 집중(재고 행 잠금, 0~1단계) ② 선착순 쿠폰(몇 초에 평소의 약 100배, 2~3단계) ③ 인기 순위 조회(키 하나에 읽기 집중, 초당 1,000회 가정) ④ 전시 조회(철회가 즉시 반영돼야 함) |
| 근거 | [트래픽 가정](../traffic-assumptions.md), [ADR 0003](../adr/0003-first-come-coupon-loss.md), [ADR 0004](../adr/0004-hot-key-stampede.md) |
| 한계 | 수치는 전부 가정이거나 노트북 1대의 측정이며 운영 목표가 아닙니다 |

## 4. 경계 — gateway만 열고, 안쪽은 토큰으로

| 경계 | 규칙 | 위치 |
|---|---|---|
| 바깥 → 안 | gateway만 열고, `/internal/**`·`/dev/**`·`/actuator/**`는 라우팅하지 않음(404) | `services/gateway/boot/src/main/resources/application.yml`, `PathGuardFilter` |
| 서비스 → 서비스 | `/internal/**`은 `X-Internal-Service-Token`, Kafka 메시지는 서명 없이 브로커 인증·인가([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md)). 토큰의 한계는 [06](06-crosscutting.md) | [인증](../../.claude/rules/architecture-edge.md#인증), [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약) |
| 안 → PG·업체 | 결과 불명을 실패로 보지 않음. 서킷 `tosspayments`·`message-vendor` | [ADR 0002](../adr/0002-payment-result-unknown.md) |
