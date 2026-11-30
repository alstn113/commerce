# 05. 배포(AWS): 놓는다면 어디에 어떻게

[← 아키텍처 안내](README.md) · [이전: 04 데이터](04-data.md) · [다음: 06 횡단 관심사 →](06-crosscutting.md)

> **결론:** **AWS에 배포한 적이 없고, 이 문서는 「놓는다면」의 설계 초안입니다.** 기본값은 실행 단위 10개를 모두 ECS on Fargate의 프라이빗 서브넷에 두고(ALB → gateway가 유일한 입구), 데이터는 Aurora MySQL·MSK·ElastiCache·OpenSearch Service 관리형으로 두는 것입니다([ADR 0006](../adr/0006-aws-compute-ecs-fargate.md), `proposed`). 시험의 엔진 버전은 AWS 지원 범위에 맞춰 두었고(Valkey 9.0·OpenSearch 3.9·MySQL 8.4·Kafka 4.1, 3절 표의 「지원 확인」), 가장 큰 모호함은 실제 PG 연결 코드가 없다는 것, 헬스 체크·지표 수집 경로가 아직 없다는 것, AWS에 올려 보지 않아 TLS·권한·nori 패키지 연결을 모른다는 것입니다.

**이 문서가 답하는 질문:** 서비스와 저장소를 AWS의 무엇에 어떻게 놓나, 로컬과 무엇이 다르며 무엇을 아직 모르나.

표기: 공식 문서로 확인한 것은 「확인」이고 근거는 4절 출처 번호(출처 N)로 적습니다. 내가 정한 선택은 `[판단]`, AWS에 올려 보지 않았거나 문서를 열지 않아 모르는 것은 「미확인」입니다. 리전은 서울(ap-northeast-2) 가정 `[판단]`입니다.

## 1. 배치도 — 앱은 프라이빗 서브넷의 Fargate, 바깥 입구는 ALB 하나

```mermaid
flowchart TB
    client(["클라이언트"]) --> alb
    pgx["결제 PG"]:::ext

    subgraph vpc["VPC (AZ 2개)"]
        subgraph pub["퍼블릭 서브넷 ×2 (AZ마다 1)"]
            alb["ALB<br/>(유일한 입구)"]
            nat["NAT Gateway<br/>(AZ마다 1)"]
        end
        subgraph priv["프라이빗 서브넷 ×2 (AZ마다 1)"]
            subgraph ecs["ECS 클러스터: Fargate 태스크"]
                gw["gateway ×2"]
                apps["user · order-api<br/>coupon-api · notification<br/>catalog-api · display"]
                workers["order-worker · coupon-worker<br/>catalog-worker"]
            end
            data[("데이터 계층 (관리형, 2 AZ)<br/>Aurora MySQL · MSK<br/>ElastiCache ×3 · OpenSearch")]
        end
    end

    subgraph mgd["VPC 밖 관리 서비스"]
        ecr["ECR"]
        sm["Secrets Manager"]
        obs["AMP + AMG 또는 CloudWatch"]
    end

    alb --> gw
    gw -->|"내부 주소"| apps
    ecs --> data
    ecs -->|"PG 호출(NAT 경유)"| pgx
    ecs -.->|"이미지·비밀·지표·로그"| mgd

    classDef ext stroke-dasharray: 4 3
```

| 항목 | 값 | 이유 |
|---|---|---|
| 서브넷 | 퍼블릭 2 + 프라이빗 2, AZ 2개 | EKS 문서가 최소 요건(AZ 2개의 서브넷 2개)과 권장 구성으로 적은 것을 VPC 배치의 참고로 씀(출처 2) |
| 데이터 노드 위치 | 프라이빗 서브넷(앱과 같은 서브넷) `[판단]` | 데이터 전용 서브넷 2개를 더 두는 안은 모호함으로 둠 |
| NAT | AZ마다 1개 | AZ 독립과 AZ 간 비용 절감을 권함(출처 2). 비용은 3절 표 「환경·비용」 |
| 보안 그룹 | ALB → gateway → 서비스 → 데이터 저장소 순으로만 허용 `[판단]` | 서비스 포트를 바깥에 열면 gateway의 요청 제한·경로 차단을 건너뜀([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)) |

## 2. 매핑 — 로컬의 각 부분이 AWS의 무엇이 되나 `[판단]`

ECS on Fargate를 고른 이유와 EKS 등과의 비교는 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)이 정본입니다.

| 로컬 | AWS | 배치·설정 | 이유·메모 |
|---|---|---|---|
| 앱 jar 7개 / 실행 단위 10개 | ECS 서비스(Fargate 태스크), 프라이빗 서브넷 2개에 분산 | 실행 단위마다 ECS 서비스 하나. order·coupon·catalog는 api·worker 둘(아래 표) | 크기는 측정하지 않았음. 이미지는 서비스(jar)당 하나이고 api·worker는 같은 이미지에 역할 인수만 다름 |
| gateway :8000 | ALB(퍼블릭) → gateway 태스크 | 외부에는 ALB만 열고 서비스 포트는 사설 | 바깥은 gateway만 열라는 규칙([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)) |
| 없음(평문 `localhost`) | Route 53 → ALB, ACM 인증서, (선택) WAF | ALB에 인증서를 붙이고 도메인을 ALB로 향하게 함 `[판단]` | 「미확인」: 레코드·인증서·WAF 연결을 공식 문서로 확인하지 않았음 |
| 서비스 사이 주소 | 서비스별 내부 로드밸런서 주소를 gateway의 업스트림에 적음 | 대안은 ECS Service Connect(서비스 디스커버리 제공, 출처 1) | 먼저 내부 LB로, 서비스가 늘면 재검토 `[판단]`. 지금 업스트림이 정적 목록이고 헬스 체크가 없음(3절 표) |
| 이미지 | ECR, 서비스당 리포지토리 | 태그 = 커밋 | Dockerfile·CI가 아직 없음(3절 표) |
| MySQL 5개 | Aurora MySQL(8.4 호환) 클러스터 하나에 스키마 5개 | 서비스마다 DB 계정을 두고 자기 스키마 권한만 줌. 쓰기는 Writer 엔드포인트 | database-per-service의 가장 느슨한 형태(출처 11). 클러스터가 하나라 장애·부하가 같이 감 |
| Kafka | MSK Provisioned(Kafka 4.1.x) | AZ당 브로커 1대 이상, AZ 2개면 2대 이상(출처 3·4) | 토픽 복제 수는 3절 표 「Kafka(MSK)」 |
| Redis 3 용도 | ElastiCache(Valkey 9.0, 노드 기반·클러스터 모드 끔) 용도별 3개: 쿠폰·요청 제한 / 랭킹(`noeviction`) / 전시(`allkeys-lru`) | 퇴출 정책은 파라미터 그룹으로 정함(출처 7). Serverless를 안 쓰는 이유는 3절 표 「Redis(ElastiCache)」 `[판단]` | 랭킹 Redis를 쿠폰 Redis와 나누는 것은 IaC가 지킴(앱은 검사하지 않음). 퇴출·메모리 알림은 CloudWatch로 `[판단]` |
| OpenSearch | OpenSearch Service 도메인 1개(3.9), 2 AZ | nori 포함 | 버전·nori는 3절 표 |
| 비밀 | Secrets Manager | `INTERNAL_SERVICE_TOKEN`, `USER_SIGNING_KEY`(PKCS#8 PEM), DB 비밀번호를 태스크에 주입 | 앞 둘은 비면 기동에 실패하는 값 |
| 없음 | 서비스(또는 공통)마다 태스크 IAM 역할(실행 역할) `[판단]` | ECR 이미지 받기·Secrets Manager 읽기·CloudWatch Logs 쓰기에 필요하다고 봄. 앱 코드는 AWS API를 부르지 않음 | 「미확인」: 역할 구분과 정책을 공식 문서로 확인하지 않았음 |
| 지표 | AMP + AMG(또는 CloudWatch) | 관리 포트는 보안 그룹으로 수집기에서만 닿게 막아야 하고(앱은 주소를 검사하지 않음) 같은 태스크의 사이드카가 아니어도 수집기가 읽을 수 있음 | AMP·AMG는 서울 지원 확인(출처 12·13). 사이드카는 3절 표 「헬스 체크·지표」 |
| 로그 | CloudWatch Logs | 앱은 콘솔 출력만 함(로그 설정 파일 없음) | 연결 방법은 3절 표 「비밀·로그」 |

**서비스별 api·worker 배치 `[판단]`.** 같은 jar를 Spring 프로필 `api` / `worker`로 나눠 ECS 서비스 둘로 올립니다(태스크 정의의 환경 변수 `SPRING_PROFILES_ACTIVE=api` 또는 `worker`, 프로필을 안 주면 한 프로세스가 둘을 다 함). 규칙은 [서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)입니다.

| 서비스 | api(HTTP만) | worker(스케줄러·Kafka 소비자만) | 시작 개수 | 이유 |
|---|---|---|---|---|
| order | 결제·주문·상품 API, 내부 읽기 API | [릴레이](README.md#2-용어--이-문서들에-자주-나오는-말) 3종, [대사](README.md#2-용어--이-문서들에-자주-나오는-말)·만료·보류 취소·사건 정리, 쿠폰 결과 소비자 | api 2 / worker 1 | 릴레이는 [임대](README.md#2-용어--이-문서들에-자주-나오는-말)로 나누고 대사류는 ShedLock으로 한 대만 일해서 worker를 늘려도 일이 늘지 않음 |
| coupon | 발급·reserve·응모 API | 명령 소비자, 선착순 소비자, 입장 배치, 재발행 배치 | api 2 / worker 1 | worker를 여러 대 두면 입장 배치가 겹치는지는 확인 안 함 |
| catalog | 검색·인기 API | 색인·랭킹 소비자, 재색인·재구축·스냅샷 갱신 | api 2 / worker 1 | 재색인은 worker 한 대 전제. 스냅샷 갱신은 락이 없어 worker가 겹쳐도 안전하고 api는 갱신하지 않아 worker가 멈추면 낡은 값을 최대 60초 준 뒤 503 |
| notification | 나누지 않음, 2 | 같은 태스크에 소비자·발송 배치 | 2 | 임대로 나눠 발송 |
| display | 나누지 않음 | – | 상시 2, 롤링 때 추가 태스크 없이, 오토스케일 상한 2 | order의 display 몫이 2칸이라 3대 이상이면 503 `PRODUCT_READ_BUSY`([전시 읽기 장애 대응](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응)) |
| user·gateway | 나누지 않음 | – | 각 2(AZ마다 1) | user는 모든 서비스의 [JWKS](README.md#2-용어--이-문서들에-자주-나오는-말) 원천 |

## 3. 로컬과 다른 점·모호함 — 막는 곳은 PG·헬스 체크·MSK·이미지·비밀·Aurora

상태는 AWS 쪽 이야기입니다. 「지원 확인」은 공식 문서에서 지원을 확인한 것(출처 N)이고, 「미확인」은 AWS에 올려 보지 않았거나 문서를 열지 않아 TLS·권한·연결·동작을 모르는 것입니다. 마지막 열은 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)을 `accepted`로 올리는 조건(order api 하나를 Fargate에 올려 Aurora·MSK에 붙이고 응답함)을 하려면 먼저 풀어야 하는가입니다.

| 무엇 | 지금(로컬) | AWS에서 | 상태 | ADR 0006 `accepted`를 막나 |
|---|---|---|---|---|
| 결제 PG | `FakeTossPayments`는 `local`·`test` 프로필에서만 빈이 만들어지고 실제 `TossPaymentsClient` 구현이 없습니다. | 다른 프로필이면 order가 기동하지 않을 것으로 보입니다 `[판단]`(기동해 보지 않음). 가짜 PG를 AWS에서도 쓸지 별도 프로필을 둘지 정하고 `OrderConfig`를 고칩니다. | 미확인 | 예 |
| 헬스 체크·지표 | `/actuator/health`가 노출 목록(`include: prometheus`)에 없고 접근 기본값이 `none`, 관리 포트 기본값이 `-1`이라 ALB·ECS 헬스 체크 경로가 없어 보입니다(보안 설정은 `/actuator/health/**`를 열어 둠, 기동 안 해 봄). 지표는 인수(`--management.server.port`)로 켠 관리 포트에만 열리고(바인딩 주소는 local 프로필만 루프백) Alertmanager가 없습니다. | 헬스 경로와 수집 방식을 정합니다([모니터링](../../infra/monitoring/README.md)). **운영에서는 관리 포트가 수집기의 보안 그룹에서만 닿아야 합니다.** 앱에는 주소 검사가 없고 `prometheus` 하나만 노출하는 접근 설정만 남아 있어서, 보안 그룹이 열리면 지표가 그대로 보입니다. 수집기를 사이드카로 둘지 별도 수집기로 둘지, 알림 경로는 미정입니다. | AMP·AMG 서울 지원 확인(출처 12·13), 헬스 경로·수집 방식 미확인 | 예 |
| Kafka(MSK) | `localhost:9092`, 인증·TLS 설정이 없고 토픽은 `local`·`test` 프로필의 `KafkaTopicConfig`가 파티션 3·복제 수 1로 만들어 브로커 2대여도 복제본이 없습니다(`acks=all`은 그대로). | MSK Provisioned(Kafka 4.1.x)가 기본값 `[판단]`이고 접속 주소·TLS·IAM 접근 제어([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md): 서비스 역할마다 토픽 권한)를 더합니다. 토픽은 앱이 아니라 IaC가 만들고 복제 수·보존은 아래 3.1 표를 따릅니다. Serverless에서 멱등 프로듀서·소비 그룹이 되는지와 접속 인증 방식은 확인 못 했고 소비 시험(`ProductIndexingIT` 등)으로 확인합니다. | 지원 확인(출처 3·4), 동작 미확인 | 예 |
| 이미지·배포 정의 | 컨테이너 이미지 정의(Dockerfile)·CI·배포 정의가 없고 `./gradlew`·jar를 직접 실행합니다. | 이미지를 만들어 ECR에 올리고 ECS 서비스로 정의합니다(Dockerfile·CI 신설). | 미확인 | 예 |
| 비밀·로그 | `local` 프로필 yml에만 DB `root`/`root`(환경변수 `<서비스>_DB_USERNAME`·`_PASSWORD`의 기본값)와 고정 서비스 토큰(`local-internal-service-token`)이 있고, 기본 설정은 DB 계정을 환경변수(`SPRING_DATASOURCE_USERNAME`·`_PASSWORD`)로 받으며, 앱은 환경변수·콘솔 로그만 씁니다. | Secrets Manager 값으로 덮어쓰고 콘솔 로그를 CloudWatch Logs로 보냅니다. ECS에서 비밀·로그를 어떻게 연결하는지 공식 문서를 열지 않았습니다. | 미확인 | 예 |
| Aurora MySQL·스키마 변경 | 시험은 `mysql:8.4.13.1`이고 ngram FULLTEXT(`products.name`, `V1__init.sql`에 있어 Flyway가 기동 때 만남)·`REPEATABLE READ` 읽기 스냅샷에 기댑니다. 배치 잠금은 세션 잠금(`GET_LOCK`)이 아니라 ShedLock의 `shedlock` 테이블이라 RDS Proxy의 세션 고정을 일으키지 않습니다. 배포 전이라 `V1__init.sql`을 직접 고칩니다. | Aurora MySQL 8.4 호환 버전이 있고 클러스터 하나에 스키마 5개를 둡니다(격리가 약함). 두 기능이 Aurora에서 같은지는 확인 못 했고(`ProductReadSnapshotIT` 등을 Aurora에서 실행), 한 번 배포하면 Flyway 체크섬 때문에 `V2` 이상을 추가해야 합니다([규칙](../../.claude/rules/architecture.md#트랜잭션과-영속성)). | 지원 확인(출처 10), 동작 호환 미확인 | 예 |
| Redis(ElastiCache) | 랭킹 Lua가 임시 키를 스크립트 안에서 만들어 클러스터 슬롯을 보장하지 못해 단일 노드를 전제하고(`apply.lua` 머리 주석), 대기열 Lua는 `HPEXPIREAT ... FIELDS`(해시 필드 만료)를 씁니다(`RedisWaitingRoom.kt`). 접속 설정은 host·port·타임아웃뿐(비밀번호·TLS 항목 없음)이고 시험은 Valkey 9.0.8로 통과했으며 `WaitingRoomIT`는 필드가 실제로 사라지는 것까지 봅니다. | 노드 기반·클러스터 모드 끔 ElastiCache Valkey 9.0 셋으로 둡니다(해시 필드 만료는 Valkey 9.0부터라 Redis OSS는 못 쓰고, Serverless는 클러스터 모드 전용이라 랭킹의 단일 노드 전제와 충돌하며 `RankingRedisGuard`가 클러스터·센티넬을 거절). 접속 TLS·권한과 실제 ElastiCache에서의 동작은 확인 못 했습니다. | 지원 확인(출처 5~7), TLS·권한·동작 미확인 | 아니오 |
| OpenSearch·nori | 시험 서버를 3.9.0으로 맞췄고 클라이언트 `opensearch-java` 3.10.0은 그대로 둡니다. 3.9.0 nori 이미지로 `OpenSearchNoriImageIT`·`OpenSearchClientSmokeIT`를 통과했습니다(AWS 도메인에서는 안 돌려 봄). | 지원 목록에 3.9가 있고 Nori Analysis는 최소 1.3부터 지원하는 선택 플러그인입니다. 도메인에 nori 패키지를 연결하는 방법과 그 뒤 분석기 동작은 확인 못 했고, 안 되면 직접 운영(ECS·EC2)을 봅니다. | 지원 확인(출처 8·9), 연결·동작 미확인 | 아니오 |
| gateway·서비스 사이 주소 | gateway가 정적 목록(`simple` 디스커버리)으로 업스트림을 찾고 `jwk-set-uri`·`coupon-base-url`도 로컬 주소입니다. 요청 제한 키는 기본이 접속 주소이고 `commerce.rate-limit.trusted-proxy-hops`를 주면 `X-Forwarded-For`에서 센 주소입니다(`KeyResolver`). | 내부 로드밸런서 주소로 바꾸고 JWKS는 TLS 위에서만 받습니다. gateway 앞이 ALB 한 대면 `trusted-proxy-hops=1`로 줍니다(안 주면 모든 클라이언트가 ALB 주소 한 키로 뭉침, [알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)). 주소 단위의 거친 제한은 ALB에 붙인 AWS WAF 속도 기반 규칙이 맡습니다(WAF가 전달 IP 헤더 기준으로도 집계하는지는 확인 못 했고 ALB 연결 뒤 동작도 미확인). | Service Connect 지원 확인(출처 1), 내부 LB와 무엇이 맞는지 미확인 | 아니오 |
| 인스턴스 시계(display) | 인스턴스 시계가 DB `NOW(6)`와 1초 넘게 어긋나면 503이던 검사를 걷었습니다. 어긋남은 `display_clock_offset_seconds` 게이지로만 봅니다. | 시계 동기화는 인프라 몫입니다. EC2는 Amazon Time Sync Service(링크 로컬 NTP)에 접근할 수 있지만 Fargate에서의 동작은 확인하지 못했습니다. 알림은 `abs(display_clock_offset_seconds)`가 기준을 넘는 상태가 이어지면 울리게 합니다(규칙은 아직 없음). 예약 공개 경계는 서버마다 시계 오차만큼 갈립니다. | 미확인 | 아니오 |
| 환경·비용 | 프로필은 `local`·`test`뿐이라 dev·prod 분리 단위(계정·VPC·네임스페이스)가 없고, 요금표를 열지 않았습니다. | 환경은 하나만 두고 올렸다 내리는 안부터 갑니다. 시간당 과금 항목은 Fargate vCPU·메모리, MSK 브로커, NAT, Aurora, OpenSearch, ElastiCache 3개이고 견적은 AWS 요금 계산기로 냅니다. | 미확인 | 아니오 |

### 3.1 Kafka 토픽: 운영은 IaC가 만들고 앱은 만들지 않음

앱이 토픽을 만드는 `NewTopic`은 `order`·`coupon`·`catalog`·`notification`의 `KafkaTopicConfig`(`@Profile("local", "test")`) 한 곳씩에만 있고 단일 브로커용(파티션 3·복제 1)입니다. 운영 프로필에는 이 빈이 없어 앱이 뜰 때 토픽을 만들지 않고, 서비스 IAM 역할에도 `CreateTopic`을 주지 않습니다([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md)). 아래 값은 IaC가 만들 때의 설계 초안이며 AWS에 올려 본 적이 없습니다.

| 토픽 | 파티션 | 복제 수 | `min.insync.replicas` | 보존(`retention.ms`) | 근거 |
|---|---|---|---|---|---|
| `order-events` | 3 | 3 | 2 | 7일 | 파티션은 코드의 소비자 동시성 3과 맞춘 값(로컬에서 쓰는 값 그대로). 정본이 DB(outbox)라 Kafka 보존은 소비자가 멈췄다 돌아올 시간만 덮으면 되며 Kafka 기본값(7일)과 같음 `[판단]` |
| `order-events.DLT`, `order-events.catalog-ranking.DLT` | 3 | 3 | 2 | 14일 | 사람이 원인을 확인하고 재투입할 시간 `[판단]` |
| `product-events` | 3 | 3 | 2 | 7일 | 위와 같음 |
| `product-events.DLT` | 3 | 3 | 2 | 14일 | 위와 같음 |
| `coupon-usage-commands` | 3 | 3 | 2 | 7일 | 결과가 없으면 주문이 기한마다 같은 명령을 다시 발행하므로 길게 둘 필요 없음 |
| `coupon-usage-commands.DLT` | 3 | 3 | 2 | 14일 | 위와 같음 |
| `coupon-usage-results` | 3 | 3 | 2 | 7일 | 위와 같음 |
| `coupon-usage-results.DLT` | 3 | 3 | 2 | 14일 | 위와 같음 |
| `coupon-issue-requests` | 3 | 3 | 2 | 7일 | 접수 뒤 배치가 다시 발행함 |
| `coupon-issue-requests.DLT` | 3 | 3 | 2 | 14일 | 위와 같음 |

- **DLT 파티션 수는 원본 이상으로 둡니다.** Spring Kafka의 `DeadLetterPublishingRecoverer` 기본 동작은 원본과 같은 파티션 번호로 `<토픽>.DLT`에 보내므로 DLT가 더 적으면 발행이 실패합니다. 이 저장소의 recoverer는 파티션을 `-1`(아무 곳)로 지정해 지금은 이 규칙에 기대지 않지만, 기본 동작에 기대는 후속 변경이 깨지지 않게 같은 값으로 둡니다. 로컬 선언은 `KafkaTopicContractTest`가 지킵니다(IaC에는 같은 시험이 없음).
- **복제 3·`min.insync.replicas` 2는 브로커가 3대 이상이어야 합니다.** 이 문서의 기본 배치(2 AZ, AZ당 1대)에서는 만들 수 없으므로 3 AZ로 올리거나, 2대로 둔다면 복제 2·`min.insync.replicas` 1로 낮추고 내구성이 줄어든다는 것을 받아들여야 합니다. 이 결정은 아직 하지 않았습니다.
- 프로듀서는 `acks=all`이라 `min.insync.replicas` 2에서는 복제본 한 대가 내려가도 쓰기가 계속되고 두 대가 내려가면 쓰기가 실패합니다. outbox 릴레이는 실패한 발행을 다시 시도하므로 데이터는 잃지 않습니다.

## 4. 출처 — 모두 AWS 공식 문서

| # | 문서 | 확인한 사실 | 쓴 곳 |
|---|---|---|---|
| 1 | [컨테이너 서비스 선택](https://docs.aws.amazon.com/decision-guides/latest/containers-on-aws-how-to-choose/choosing-aws-container-service.html) | ECS Service Connect는 서비스 디스커버리와 AZ 인지 라우팅을 준다. ECS·EKS 비교와 Fargate 한도는 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)이 씀 | 2절 서비스 사이 주소, 3절 |
| 2 | [EKS 서브넷](https://docs.aws.amazon.com/eks/latest/best-practices/subnets.html) | 클러스터(EKS)는 서로 다른 AZ의 서브넷 최소 2개를 요구하고, 퍼블릭 2 + 프라이빗 2(AZ 2개)와 AZ마다 NAT Gateway를 권한다. EKS 문서라 VPC 배치의 참고로만 씀 | 1절 |
| 3 | [MSK란](https://docs.aws.amazon.com/msk/latest/developerguide/what-is-msk.html) | AZ당 브로커 최소 1대이고 Provisioned(Standard·Express)와 Serverless가 있다 | 2절 Kafka, 3절 |
| 4 | [MSK 지원 Kafka 버전](https://docs.aws.amazon.com/msk/latest/developerguide/supported-kafka-versions.html) | Kafka 4.1.x를 지원한다 | 2절 Kafka, 3절 |
| 5 | [ElastiCache란](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/WhatIs.html) | ElastiCache Serverless는 Valkey 7.2+·Redis OSS 7.1과 호환된다 | 3절 |
| 6 | [ElastiCache 엔진 버전](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/engine-versions.html) | Valkey 7.2.6~9.1을 지원하고 Redis OSS는 7.1까지다. 해시 필드 만료는 Valkey 9.0부터다 | 2절 Redis, 3절 |
| 7 | [핵심 구성요소](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/WhatIs.corecomponents.html), [파라미터 그룹](https://docs.aws.amazon.com/AmazonElastiCache/latest/dg/ParameterGroups.Engine.html) | Serverless는 클러스터 모드로만 돌고 TLS 클라이언트만 받는다. 노드 기반은 단일 샤드(클러스터 모드 끔)로 만들 수 있고 `maxmemory-policy`는 파라미터 그룹으로 정한다 | 2절 Redis, 3절 |
| 8 | [OpenSearch Service란](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/what-is.html) | 문서에 적은 지원 버전은 3.9까지다 | 3절 |
| 9 | [OpenSearch 플러그인](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/supported-plugins.html) | Nori Analysis는 최소 1.3부터 지원한다 | 3절 |
| 10 | [Aurora MySQL 버전](https://docs.aws.amazon.com/AmazonRDS/latest/AuroraUserGuide/AuroraMySQL.Updates.Versions.html) | MySQL 8.4 호환 버전(엔진 버전 `8.4.mysql_aurora.8.4.x`)이 있다 | 2절 MySQL, 3절 |
| 11 | [AWS 권고 가이드: database-per-service](https://docs.aws.amazon.com/prescriptive-guidance/latest/modernization-data-persistence/database-per-service.html) | 서비스마다 자기 데이터 저장소를 갖고 다른 서비스는 API로만 접근한다 | 2절 MySQL |
| 12 | [AMP 엔드포인트](https://docs.aws.amazon.com/general/latest/gr/prometheus-service.html) | 서울 리전이 포함된다 | 2절 지표, 3절 |
| 13 | [AMG 지원 리전](https://docs.aws.amazon.com/grafana/latest/userguide/what-is-Amazon-Managed-Service-Grafana.html) | 서울 리전이 포함된다 | 2절 지표, 3절 |
