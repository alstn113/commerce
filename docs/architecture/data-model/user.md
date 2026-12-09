# 사용자 데이터 모델

[← 데이터 모델 안내](../04-data.md)

`user_db`는 회원 가입과 로그인에 사용하는 계정 원본을 보관합니다. `users.id`는 계정의 식별자이고 이메일은 로그인에 쓰는 유일한 값입니다.

```mermaid
erDiagram
    users {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar name
        varchar role
        datetime created_at
    }
```

- 가입과 로그인에서는 이메일의 앞뒤 공백을 제거하고 소문자로 변환합니다. 동시에 같은 이메일로 가입해도 `uk_users_email`이 하나만 허용합니다. 저장 어댑터는 이 제약 위반을 이메일 중복 오류로 돌려줍니다.
- `password_hash`에는 BCrypt 해시를 저장합니다. `role`은 기본값이 `USER`이고 애플리케이션의 열거형은 `USER`, `ADMIN`을 허용합니다. DDL은 문자열의 필수 여부와 기본값을 정하며 열거형 범위는 검사하지 않습니다.
- 로그인하면 `users.id`를 JWT의 `sub`에, 역할을 `roles`에 담습니다. 주문·쿠폰·알림이 저장하는 `user_id`는 계정 원본을 가리키는 값으로, 서비스 사이 외래 키 제약은 없습니다. 발급한 액세스 토큰을 저장하는 테이블도 없습니다.
- 알림 서비스는 SES로 발송할 때 사용자 내부 API에서 현재 이메일 주소를 조회합니다. 알림 DB에는 이메일 주소를 복사하지 않습니다.

[Flyway 마이그레이션](../../../services/user/infra/src/main/resources/db/migration/V1__init.sql) · [이메일 정규화](../../../services/user/core/src/main/kotlin/com/commerce/user/domain/Email.kt) · [저장 어댑터](../../../services/user/infra/src/main/kotlin/com/commerce/user/infra/persistence/UserPersistenceAdapter.kt) · [JWT 발급](../../../services/user/infra/src/main/kotlin/com/commerce/user/infra/token/JwtAccessTokenAdapter.kt)

## 용어와 구조 검토

- `role`은 **계정의 역할**입니다. JWT의 `roles`가 배열이더라도 계정 한 건에 저장하는 역할은 하나입니다. 역할을 여러 개 부여하는 요구가 생기면 그때 계정과 역할 관계를 모델링할 수 있습니다.
- `password_hash`의 길이 60은 현재 BCrypt 출력에 맞습니다. 다른 해시 형식을 도입하면 저장 길이와 기존 계정의 해시를 검증·교체하는 경로를 함께 확인해야 합니다. 역할 목록과 해시 형식이 현재 범위에 머무는 동안은 별도 테이블이 필요하지 않습니다. [역할 열거형](../../../services/user/core/src/main/kotlin/com/commerce/user/domain/UserRole.kt) · [BCrypt 어댑터](../../../services/user/infra/src/main/kotlin/com/commerce/user/infra/password/BCryptPasswordHashAdapter.kt)
