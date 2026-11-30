# 01. 컨텍스트: 누구와 통신하나

[← 아키텍처 안내](README.md) · [다음: 02 컨테이너 →](02-containers.md)

> **결론:** commerce는 gateway(8000) 한 곳으로만 바깥 요청을 받는 서비스 7개짜리 학습용 커머스입니다. 바깥에는 사람 둘(구매자·관리자)과 외부 시스템 둘(결제 PG, 문자·푸시 업체)이 있고, **둘 다 진짜가 아니라 가짜입니다.** 트래픽은 상품 하나의 주문, 선착순 쿠폰, 인기 순위 조회에 몰린다고 가정했습니다.

**이 문서가 답하는 질문:** 시스템 밖에 누가 있고 무엇을 주고받나, 어떤 사업이고 어디서 트래픽이 몰리나.

## 1. 시스템 바깥 — 사람 둘, 외부 둘

```mermaid
flowchart LR
    buyer(["구매자"])
    admin(["관리자"])
    subgraph sys["commerce"]
        gw["gateway :8000<br/>유일한 입구"]
        svc["서비스 6개<br/>order · notification …"]
    end
    pg["결제 PG<br/>(가짜)"]:::ext
    vendor["문자·푸시 업체<br/>(가짜)"]:::ext

    buyer -->|"JWT"| gw
    admin -->|"JWT(ADMIN)"| gw
    gw --> svc
    svc -->|"승인·조회·취소"| pg
    pg -.->|"웹훅"| gw
    svc -->|"발송"| vendor

    classDef ext stroke-dasharray: 4 3
```

웹훅은 gateway의 `order-product-webhook` 라우트(`POST /api/v1/webhooks/toss`)를 지나 order로 들어옵니다. PG를 부르는 것은 order이고, 업체를 부르는 것은 notification입니다. 업체는 구매자에게 문자·푸시를 보냅니다.

## 2. 바깥과 주고받는 것 — 구매자·관리자·PG·업체

| 누가 | 무엇을 | 어디로 들어오나 | 언제·조건 | 왜(근거) |
|---|---|---|---|---|
| 구매자 | 가입·로그인, 상품 검색·조회, 장바구니·주문·결제·취소, 쿠폰 발급·선착순 응모, 인기 순위·전시 조회, 내 알림 | gateway → 각 서비스 | `Authorization: Bearer <JWT>`. 상품 조회·검색·인기·전시 조회·가입·로그인은 토큰 없이 | [인증](../../.claude/rules/architecture-edge.md#인증) |
| 관리자 | 상품·SKU 등록·수정·삭제, 쿠폰 템플릿 생성, 전시 편집·공개·철회 | gateway → order·coupon·display | JWT `roles`에 `ADMIN`. user DB의 `users.role`을 바꿔 만들고, 로컬(`local` 프로필)에서는 user가 기동 때 `admin@commerce.local` 계정을 만듦 | 같은 문서 |
| 결제 PG(가짜) | 승인(confirm)·조회·취소·거래·정산 대조에 답하고, 결과를 웹훅으로 알림 | order → PG, PG → gateway → order | 승인 지연 300ms는 `[가정]`. 가짜 PG를 켜는 프로필 조건은 [05](05-deployment-aws.md)가 정본 | [ADR 0002](../adr/0002-payment-result-unknown.md) |
| 문자·푸시 업체(가짜) | 알림 발송(수신자는 사용자 ID로 넘김) | notification → 업체 | 실패 5번이면 `DEAD`, 업체 서킷이 열리면 보내지 않고 미룸 | [외부 호출 장애 처리](../../.claude/rules/architecture.md#외부-호출-장애-처리) |

웹훅에는 서명이 없어 본문을 믿지 않고, 우리 결제 시도가 있을 때만 PG에 다시 조회해 반영합니다.

## 3. 사업 관점 — SKU로 팔고, 몰리는 곳은 네 군데

| 항목 | 내용 |
|---|---|
| 무엇을 파나 | 상품은 이름·카테고리·옵션 축(예: 색상·크기)과 **SKU(구매 단위)** 로 팝니다. 장바구니·주문·재고·가격은 SKU 기준입니다. 어떤 상품군인지는 정하지 않았습니다 `[판단]` |
| 돈이 오가는 길 | 장바구니 → 주문(재고 차감) → 쿠폰 예약 → 카드 승인 → 쿠폰 확정. 취소는 PG 취소 후 재고·쿠폰 복원 |
| 어디서 몰리나 | ① 인기 상품 하나에 주문 집중(재고 행 잠금, 0~1단계) ② 선착순 쿠폰(몇 초에 평소의 약 100배, 2~3단계) ③ 인기 순위 조회(키 하나에 읽기 집중, 초당 1,000회 가정) ④ 전시 조회(철회가 즉시 반영돼야 함) |
| 근거 | [트래픽 가정](../traffic-assumptions.md), [ADR 0003](../adr/0003-first-come-coupon-loss.md), [ADR 0004](../adr/0004-hot-key-stampede.md) |
| 한계 | 수치는 전부 가정이거나 노트북 1대의 측정이며 운영 목표가 아닙니다 |

## 4. 경계 — gateway만 열고, 안쪽은 토큰으로

| 경계 | 규칙 | 위치 |
|---|---|---|
| 바깥 → 안 | gateway만 열고, `/internal/**`·`/dev/**`·`/actuator/**`는 라우팅하지 않음(404) | `services/gateway/app/src/main/resources/application.yml`, `PathGuardFilter` |
| 서비스 → 서비스 | `/internal/**`은 `X-Internal-Service-Token`, Kafka 메시지는 서명 없이 브로커 인증·인가([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md)). 토큰의 한계는 [06](06-crosscutting.md) | [인증](../../.claude/rules/architecture-edge.md#인증), [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약) |
| 안 → PG·업체 | 결과 불명을 실패로 보지 않음. 서킷 `tosspayments`·`message-vendor` | [ADR 0002](../adr/0002-payment-result-unknown.md) |
