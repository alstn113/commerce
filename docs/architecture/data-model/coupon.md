# 쿠폰 데이터 모델

[데이터 소유권과 서비스 간 참조](../04-data.md)

`coupon_db`는 쿠폰 발급 조건, 고객이 받은 쿠폰, 결제 시도별 사용 상태를 보관합니다. 선착순 신청은 Valkey에 접수하고, 최종 발급 결과는 `coupon_db`에 남깁니다. 그림의 관계는 코드가 연결하는 값입니다. DB에 선언한 외래 키는 없습니다. 그림에는 주요 컬럼을 표시했습니다. [초기 DDL](../../../services/coupon/infra/src/main/resources/db/migration/V1__init.sql)에서 전체 컬럼과 제약을 볼 수 있습니다.

## 템플릿, 발급, 선착순 발급 결과

```mermaid
erDiagram
    coupon_templates ||..|| coupon_issuance_counters : "template_id"
    coupon_templates ||..o{ user_coupons : "template_id"
    coupon_templates ||..o{ first_come_issue_results : "template_id"
    user_coupons |o..o| first_come_issue_results : "user_coupon_id"

    coupon_templates {
        bigint id PK
        varchar discount_type
        bigint discount_value
        int max_issue_count
        int valid_days
        boolean first_come
    }
    coupon_issuance_counters {
        bigint template_id PK
        int issued_count
    }
    user_coupons {
        bigint id PK
        bigint user_id
        bigint template_id
        varchar status
        varchar holder_attempt_id
        datetime expires_at
        varchar source
        varchar issue_key UK
        varchar source_usage_id UK
    }
    first_come_issue_results {
        bigint template_id PK
        bigint user_id PK
        varchar status
        bigint user_coupon_id
        datetime decided_at
    }
```

- **템플릿과 발급 수.** 템플릿을 만들 때 할인 조건과 발급 한도를 저장하고 발급 수 행을 함께 만듭니다. 일반·선착순 발급 모두 남은 한도를 확인합니다. 쿠폰 저장과 `issued_count` 갱신은 한 트랜잭션에서 처리합니다. 취소로 만드는 보상 쿠폰은 이 카운터에 포함하지 않습니다. [템플릿 저장](../../../services/coupon/infra/src/main/kotlin/com/commerce/coupon/common/infra/persistence/TemplatePersistenceAdapter.kt) · [발급 수 갱신](../../../services/coupon/infra/src/main/kotlin/com/commerce/coupon/common/infra/persistence/repository/CouponTemplateQueryRepository.kt) · [일반 발급](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/issue/application/IssueCouponService.kt) · [선착순 발급](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/firstcome/application/IssueFirstComeBatchService.kt)
- **발급 쿠폰.** `user_coupons` 한 행은 고객이 받은 쿠폰 한 장입니다. 일반·선착순 발급의 `source`는 `ISSUE`이고, `issue_key`에 `사용자ID:템플릿ID`를 넣습니다. 이 컬럼의 유일 제약이 같은 고객의 같은 템플릿 중복 발급을 막습니다. 보상 발급에서는 `source`에 `COMPENSATION`, `source_usage_id`에 복원 대상이었던 사용 ID를 넣습니다. 각 사용 건에서 보상 쿠폰이 한 장만 나오는 것은 `source_usage_id`의 유일 제약이 지킵니다. `CHECK`는 발급 출처에 맞는 키가 들어 있는지 확인합니다. [발급 키](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/common/domain/IssueKey.kt) · [보상 발급](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/application/RestoreUsageService.kt)
- **선착순 발급 결과.** 워커는 같은 행사 신청을 최대 50건씩 처리하며 `first_come_issue_results`에 `ISSUED`와 쿠폰 ID 또는 `REJECTED`를 기록합니다. 복합 기본 키는 `(template_id, user_id)`입니다.

## 결제 시도별 쿠폰 사용과 처리 결과

```mermaid
erDiagram
    user_coupons |o..o{ coupon_usages : "user_coupon_id"
    coupon_usages ||..o{ coupon_usage_command_results : "usage_id"

    user_coupons {
        bigint id PK
        varchar status
        varchar holder_attempt_id
        datetime expires_at
    }
    coupon_usages {
        varchar usage_id PK
        bigint order_id
        varchar payment_attempt_id
        bigint user_coupon_id
        varchar status
        bigint discount_amount
        datetime updated_at
    }
    coupon_usage_command_results {
        varchar usage_id PK
        int sequence PK
        varchar command
        char request_hash
        int response_status
        text response_body
        datetime created_at
    }
```

- **쿠폰 상태와 사용 상태.** `user_coupons.status`는 한 장의 현재 상태(`ISSUED`, `RESERVED`, `USED`)를, `coupon_usages.status`는 한 결제 시도의 예약·확정·해제·복원·보상 결과를 기록합니다. 쿠폰이 예약 중이면 `holder_attempt_id`에서 어느 결제 시도가 잡고 있는지 확인할 수 있습니다. `EXPIRED`는 발급 쿠폰의 상태를 조회하면서 만료 시각으로 계산합니다. [발급 쿠폰 상태](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/common/domain/UserCouponStatus.kt) · [사용 상태](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/domain/UsageStatus.kt)
- **사용 ID.** `usage_id`는 `결제시도ID_쿠폰ID`입니다. 같은 조합을 `(payment_attempt_id, user_coupon_id)` 유일 제약으로도 보호합니다. 해제 명령이 예약보다 먼저 오면 쿠폰 행을 조회하지 않고 `RELEASED` 사용 기록부터 남깁니다. 이 기록에는 `order_id`와 `discount_amount`가 없으며 `user_coupon_id`는 요청의 사용 ID에서 읽습니다. 뒤늦게 온 예약은 이미 해제된 사용 기록을 보고 종료합니다. [ID 형식](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/domain/CouponUsage.kt) · [선행 해제](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/application/ReleaseUsageService.kt)
- **명령 처리 기록.** `(usage_id, sequence)`는 예약(1), 확정(2), 해제 또는 복원(3) 단계의 처리 결과를 하나씩 보관하는 기본 키입니다. `sequence`는 도착 순번이 아닌 처리 단계 번호입니다. 같은 단계 요청이 오면 `request_hash`로 요청 내용을 비교하고 이전 결과를 돌려줄 수 있습니다. 사용이 종료된 지 30일이 지나면 명령 기록을 정리하며, `coupon_usages`는 이 정리 대상에 포함되지 않습니다. [단계 정의](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/domain/CommandSequence.kt) · [결과 저장과 조회](../../../services/coupon/infra/src/main/kotlin/com/commerce/coupon/usage/infra/persistence/CommandLogPersistenceAdapter.kt) · [보관 기간](../../../services/coupon/core/src/main/kotlin/com/commerce/coupon/usage/application/PurgeCommandLogsService.kt)

## 외부 참조와 운영 테이블

- `user_coupons.user_id`, `first_come_issue_results.user_id`는 user 서비스의 고객 ID입니다. `coupon_usages.order_id`와 `payment_attempt_id`, `user_coupons.holder_attempt_id`는 order 서비스의 주문과 결제 시도 ID입니다.
- `shedlock`의 기본 키 `name`과 `lock_until`, `locked_at`, `locked_by`는 스케줄러의 중복 실행을 줄이는 임대 기록입니다. 종료된 쿠폰 명령 기록 정리와 선착순 요청 재발행에 씁니다. [스케줄러 설정](../../../services/coupon/boot/src/main/kotlin/com/commerce/coupon/config/SchedulingConfig.kt)
- 선착순 진입에 쓰는 Redis 값과 복구 범위는 [선착순 쿠폰 장애 대응 ADR](../../adr/0003-first-come-coupon-loss.md)에 있습니다.

## 용어와 구조 검토

- `coupon_issuance_counters`의 `issued_count`는 템플릿별 발급 한도를 검사하고 갱신하는 수치입니다.
- `coupon_usage_command_results`는 처리한 명령과 결과를 보관합니다. `response_status`에 응답 코드, `response_body`에 재요청 시 반환할 내용을 저장합니다. 전송을 기다리는 쿠폰 사용 명령은 order의 `coupon_usage_commands`에 있습니다.
- `first_come_issue_results`에는 워커의 최종 발급 결과가 남습니다.
- 발급 출처를 강제하는 `CHECK`는 필요한 키의 존재만 확인합니다. 반대쪽 키가 비어야 한다는 조건은 현재 발급 코드가 지킵니다. 발급 행을 별도 배치나 관리 도구에서도 직접 쓰게 되면, 기존 데이터 검증 후 출처와 두 키의 배타성을 DB에서도 검증하는 것이 적절합니다.
