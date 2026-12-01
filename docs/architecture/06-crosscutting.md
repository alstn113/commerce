# 06. 횡단 관심사: 모든 서비스 공통 규칙

[← 아키텍처 안내](README.md) · [이전: 05 AWS 배포](05-deployment-aws.md) · [다음: 07 SLO →](07-slo.md)

> **결론:** 서비스 7개가 같이 지키는 규칙은 14개이고 5묶음입니다: 전달(멱등·outbox·메시지 계약), 신뢰(인증·서비스 토큰·경계), 안정성(외부 호출·트랜잭션·시간), 운영(관측·오류·설정·역할 분리), 구조. 어기면 9개는 빌드가, 2개는 기동이 막고 3개는 리뷰로만 봅니다. 이 문서는 한 줄 요약과 정본 링크만 두고, **정본은 항상 링크 쪽**입니다. 규칙이 어긋나면 [아키텍처 규칙](../../.claude/rules/architecture.md) 쪽이 맞습니다.

**이 문서가 답하는 질문:** 서비스마다 다시 정하지 않고 모두 따르는 규칙은 무엇이고, 어디서 읽고, 어기면 무엇이 막나.

「어기면」 열의 뜻: `빌드 실패`는 그 규칙을 지키는 시험이 있어 `./gradlew test`가 막는다는 뜻이고(새 코드의 모든 경우를 덮는다는 보장은 아닙니다), `기동 실패`는 값·설정이 틀리면 서비스가 뜨지 않는다는 뜻이며, `리뷰`는 자동 검사가 없어 사람이 본다는 뜻입니다. 시험 이름은 각 정본 문서의 「검사 방법」 열에 있습니다.

## 1. 규칙 14개 — 5묶음

### 1.1 전달 — 같은 일은 한 번만, 사건은 outbox로

| 주제 | 규칙 한 줄 | 어기면 | 적용 범위 | 정본 |
|---|---|---|---|---|
| 멱등 | 받는 쪽이 중복·순서 뒤바뀜을 견딘다(키는 흐름마다 다름) | `빌드 실패` | order·coupon·notification·catalog | [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약), [ADR 0002](../adr/0002-payment-result-unknown.md), [0003](../adr/0003-first-come-coupon-loss.md) |
| outbox | 상태 변경과 사건을 한 트랜잭션에 쓰고, 확인된 것만 완료 | `빌드 실패` | order(3종), coupon(선착순 접수 재발행) | [전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약), [ADR 0001](../adr/0001-outbox-relay-bottleneck.md)·[0005](../adr/0005-outbox-claim-query.md) |
| 메시지 계약 | 서비스별 AsyncAPI와 `schemas/`가 원본이고 토픽마다 `v1/` 시험 fixture가 통과, 선택 필드 추가만 호환 | `빌드 실패` | 발행·소비하는 모든 서비스 | [메시지 계약](../../.claude/rules/dto.md#메시지-계약), [API 계약](../contracts/README.md) |

### 1.2 신뢰 — 누가 누구를 믿나

| 주제 | 규칙 한 줄 | 어기면 | 적용 범위 | 정본 |
|---|---|---|---|---|
| 인증 | user가 RS256 JWT를 발급하고 서비스마다 JWKS로 검증한다 | `빌드 실패` | user(발급), order·coupon·notification·display(검증). catalog·gateway는 검증 안 함 | [인증](../../.claude/rules/architecture-edge.md#인증) |
| 서비스 토큰 | `/internal/**`는 서비스 토큰 헤더로 막는다 | `기동 실패` | order·coupon·catalog(검증), display(order 호출에 사용) | [인증](../../.claude/rules/architecture-edge.md#인증), [알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계) |
| 경계 | 바깥은 gateway만 열고 `/internal`·`/dev`·`/actuator`는 막는다 | `빌드 실패` | gateway | [서버 분리와 내부 호출](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출) |

### 1.3 안정성 — 밖이 느리거나 틀려도 버티기

| 주제 | 규칙 한 줄 | 어기면 | 적용 범위 | 정본 |
|---|---|---|---|---|
| 외부 호출 | 실패 때 할 일을 먼저 정하고, 모자란 곳에만 서킷을 둔다 | `리뷰` | order·notification·catalog·display | [외부 호출 장애 처리](../../.claude/rules/architecture.md#외부-호출-장애-처리) |
| 트랜잭션·잠금 | 경합은 조건부 UPDATE·잠금으로, 잠금은 PK 순, 외래 키 없음 | `리뷰` | order·coupon(DB를 쓰는 서비스) | [트랜잭션과 영속성](../../.claude/rules/architecture.md#트랜잭션과-영속성), [잠금 순서](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서) |
| 시간 | 시각은 주입한 UTC `Clock`으로 읽고, 경과는 `nanoTime()`으로 잰다 | `빌드 실패` | 모든 서비스(정산 대사 크론만 `Asia/Seoul` 07:00) | [시간·경합·공유 상태](../../.claude/rules/testing.md#시간경합공유-상태) |

### 1.4 운영 — 보고, 설정하고, 나눠 띄우기

| 주제 | 규칙 한 줄 | 어기면 | 적용 범위 | 정본 |
|---|---|---|---|---|
| 관측 | 지표는 관리 포트의 `/actuator/prometheus`로만 낸다(접근 기본값 `none`, local은 루프백, 운영은 보안 그룹) | `빌드 실패` | 7개 모두 | [모니터링](../../infra/monitoring/README.md), SLO 정의·예산 정책은 [07](07-slo.md) |
| 오류·로그 | 응답엔 공개 오류 코드만, 인증값·개인정보는 로그에 안 남긴다 | `리뷰` | 모든 서비스 | [예외와 오류 응답](../../.claude/rules/exception.md), [로그](../../.claude/rules/exception.md#로그) |
| 설정·비밀 | 설정은 `application(-<프로필>).yml`, 비밀은 환경변수로 받는다 | `기동 실패` | 모든 서비스 | [서비스와 모듈](../../.claude/rules/architecture.md#서비스와-모듈), [인증](../../.claude/rules/architecture-edge.md#인증) |
| 역할 분리 | `api`·`worker` 프로필이 HTTP와 배치를 나눈다(없으면 전부) | `빌드 실패` | order·coupon·catalog | [서버 분리와 내부 호출](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출) |

### 1.5 구조 — 서비스끼리 얽히지 않기

| 주제 | 규칙 한 줄 | 어기면 | 적용 범위 | 정본 |
|---|---|---|---|---|
| 구조 경계 | 서비스는 HTTP·Kafka로만 통신하고 domain·application은 프레임워크를 모른다 | `빌드 실패` | 모든 서비스(gateway는 코드 규칙만) | [서비스와 모듈](../../.claude/rules/architecture.md#서비스와-모듈), [빌드 구성](../../.claude/rules/architecture-build.md#빌드-구성-convention-plugin) |

## 2. 안 정한 것 — 지금 없는 것 다섯

| 항목 | 지금 |
|---|---|
| 분산 추적 | 없음(추적 라이브러리가 의존성에 없음) |
| 키 회전·refresh 토큰·로그아웃 | 없음([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)) |
| 알림 전달(Alertmanager) | 없음. 알림은 Prometheus·Grafana 화면으로만 봄 |
| 서비스별 서비스 토큰·최소 권한 | 없음. 토큰 하나를 서비스들이 공유해 구분·회전이 없음 |
| 배포 환경별 설정 | `local`·`test` 프로필뿐([05](05-deployment-aws.md)의 「모호함」) |

이 표들은 「지금 코드가 하는 일」이고 목표가 아닙니다. 고치면 정본 규칙 문서와 같이 고칩니다.
