# 05. 배포(AWS): 놓는다면 어디에 어떻게

[← 아키텍처 안내](README.md) · [이전: 04 데이터](04-data.md) · [다음: 06 횡단 관심사 →](06-crosscutting.md)

서울 리전에서 운영한다고 가정한 배포 초안입니다. 외부 요청은 ALB와 gateway를 거치고, 앱은 두 가용 영역의 프라이빗 서브넷에 둡니다. [ECS on Fargate](../adr/0006-aws-compute-ecs-fargate.md)와 [Service Connect](../adr/0009-ecs-service-connect-for-internal-calls.md)는 모두 제안 단계입니다.

AWS에서 실행해 검증한 구성은 없습니다. 3절에서 실제 PG 연동, 헬스 체크, 저장소 연결에 필요한 작업을 확인할 수 있습니다. 표의 「지원 확인」은 공급자 문서에서 확인한 기능이고, `[판단]`은 이 프로젝트의 설계 선택입니다.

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
            subgraph ecs["ECS 클러스터: Fargate 태스크, 서비스마다 2대 이상(AZ마다 1)"]
                gw["gateway"]
                apps["user · order · coupon<br/>notification · catalog · display"]
            end
            data[("데이터 저장소 (관리형, 2 AZ)<br/>Aurora MySQL · ElastiCache ×3 · OpenSearch")]
            msk@{ shape: h-cyl, label: "Amazon MSK · Kafka" }
        end
    end

    subgraph mgd["VPC 밖 관리 서비스"]
        ecr["ECR"]
        sm["Secrets Manager"]
        obs["AMP + AMG 또는 CloudWatch"]
    end

    alb --> gw
    gw -->|"Service Connect 이름"| apps
    ecs --> data
    ecs -->|"메시지 발행·구독"| msk
    ecs -->|"PG 호출(NAT 경유)"| pgx
    ecs -.->|"이미지·비밀·지표·로그"| mgd

    classDef ext stroke-dasharray: 4 3
```

| 항목 | 값 | 이유 |
|---|---|---|
| 서브넷 | 퍼블릭 2 + 프라이빗 2, AZ 2개 | EKS 문서가 최소 요건(AZ 2개의 서브넷 2개)과 권장 구성으로 적은 것을 VPC 배치의 참고로 씀(출처 2) |
| 태스크 수 | 실행 단위 7개를 모두 2대 이상(합 14대)으로 시작하고 AZ마다 1대씩 | 프로덕션 컴퓨트는 AZ 2곳 이상에 두라는 권고(출처 22). Fargate의 AZ 분산은 best-effort이고 서비스 AZ 재균형은 AZ마다 태스크가 1개 이상이어야 하며 `maximumPercent` 100%에서는 못 씁니다(출처 24·25). AZ 하나를 잃어도 정상 용량을 지키려면 2 AZ에서는 정상 필요량의 2배를 둡니다(출처 23). 시작 2대는 최소값이고 실제 크기는 측정하지 않았습니다 `[판단]` |
| 데이터 노드 위치 | 프라이빗 서브넷(앱과 같은 서브넷) `[판단]` | 데이터 전용 서브넷 2개를 더 두는 안은 모호함으로 둠 |
| NAT | AZ마다 1개 | AZ 독립과 AZ 간 비용 절감을 권함(출처 2). 비용은 3절 표 「환경·비용」 |
| 보안 그룹 | ALB → gateway, 부르는 서비스 → 받는 서비스의 컨테이너 포트(Service Connect 프록시가 그 포트로 받음, 출처 15), 서비스 → 데이터 저장소 순으로만 허용 `[판단]` | 서비스 포트를 바깥에 열면 gateway의 요청 제한·경로 차단을 건너뜀([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)) |

## 2. 매핑 — 로컬의 각 부분이 AWS의 무엇이 되나 `[판단]`

ECS on Fargate를 고른 이유와 EKS 등과의 비교는 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)이 정본입니다.

| 로컬 | AWS | 배치·설정 | 이유·메모 |
|---|---|---|---|
| 앱 jar 7개 = 실행 단위 7개 | ECS 서비스(Fargate 태스크), 프라이빗 서브넷 2개에 분산 | 서비스(jar)마다 ECS 서비스 하나. 태스크 하나가 HTTP·스케줄러·Kafka 소비자를 모두 돌림(아래 표) | 크기는 측정하지 않았음. 이미지는 서비스(jar)당 하나 |
| gateway :8000 | ALB(퍼블릭) → gateway 태스크 | 외부에는 ALB만 열고 서비스 포트는 사설 | 바깥은 gateway만 열라는 규칙([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)) |
| 없음(평문 `localhost`) | Route 53 → ALB, ACM 인증서, (선택) WAF | ALB에 인증서를 붙이고 도메인을 ALB로 향하게 함 `[판단]` | 「미확인」: 레코드·인증서·WAF 연결을 공식 문서로 확인하지 않았음 |
| 서비스 사이 주소 | ECS Service Connect: 네임스페이스 하나, 받는 서비스가 엔드포인트(`http://order:8080` 등)를 만들고 부르는 쪽 앱 설정에 그 이름을 적음 | 서비스별 내부 LB를 두지 않고, 공개 ALB는 gateway 앞 하나뿐. 역할·설정 키는 아래 「서비스 사이 호출」 | [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md)(`proposed`) `[판단]`. 태스크마다 프록시 사이드카가 붙어 자원이 더 듭니다(출처 14·15) |
| 이미지 | ECR, 서비스당 리포지토리 | 태그 = 커밋 | Dockerfile·CI가 아직 없음(3절 표) |
| MySQL 5개 | Aurora MySQL(8.4 호환) 클러스터 하나에 스키마 5개 | 서비스마다 DB 계정을 두고 자기 스키마 권한만 줌. 쓰기는 Writer 엔드포인트 | database-per-service의 가장 느슨한 형태(출처 11). 클러스터가 하나라 장애·부하가 같이 감 |
| Kafka | MSK Provisioned(Kafka 4.1.x) | AZ당 브로커 1대 이상, AZ 2개면 2대 이상(출처 3·4) | 토픽 복제 수는 3절 표 「Kafka(MSK)」 |
| Redis 3 용도 | ElastiCache(Valkey 9.0, 노드 기반·클러스터 모드 끔) 용도별 3개: 쿠폰·요청 제한 / 랭킹(`noeviction`) / 전시(`allkeys-lru`) | 퇴출 정책은 파라미터 그룹으로 정함(출처 7). Serverless를 안 쓰는 이유는 3절 표 「Redis(ElastiCache)」 `[판단]` | 랭킹 Redis를 쿠폰 Redis와 나누는 것은 IaC가 지킴(앱은 검사하지 않음). 퇴출·메모리 알림은 CloudWatch로 `[판단]` |
| OpenSearch | OpenSearch Service 도메인 1개(3.9), 2 AZ | nori 포함 | 버전·nori는 3절 표 |
| 비밀 | Secrets Manager | `INTERNAL_SERVICE_TOKEN`, `USER_SIGNING_KEY`(PKCS#8 PEM), 결제 서버용 `COMMERCE_TOSS_SECRET_KEY`, DB 비밀번호를 사용하는 태스크에 주입 | 서비스별로 필요한 값만 주입 |
| 없음 | 서비스마다 IAM 역할 둘 `[판단]`: 실행 역할(`executionRoleArn`)과 태스크 역할(`taskRoleArn`) | 실행 역할은 ECS·Fargate 에이전트가 쓰는 권한이라 ECR 이미지 받기·CloudWatch Logs 쓰기·태스크 정의가 가리키는 Secrets Manager 값 주입을 두고, 앱 컨테이너는 이 자격 증명을 쓰지 못합니다(출처 37). 태스크 역할은 앱 컨테이너가 쓰는 권한이라 MSK IAM 접근 제어([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md): 서비스마다 자기 토픽·소비 그룹 권한, `CreateTopic` 없음)를 여기에 둡니다. 앱은 아직 MSK IAM 인증을 설정하지 않았습니다(3절 Kafka(MSK)) | 「미확인」: 정책 문장을 정하지 않았고 올려 보지 않았음 |
| 지표 | AMP + AMG(또는 CloudWatch) | 관리 포트는 보안 그룹으로 수집기에서만 닿게 막아야 하고(앱은 주소를 검사하지 않음) 같은 태스크의 사이드카가 아니어도 수집기가 읽을 수 있음 | AMP·AMG는 서울 지원 확인(출처 12·13). 사이드카는 3절 표 「헬스 체크·지표」 |
| 로그 | CloudWatch Logs | 앱은 콘솔 출력만 함(로그 설정 파일 없음) | 연결 방법은 3절 표 「비밀·로그」 |

**서비스별 배치 `[판단]`.** 서비스마다 `boot` jar 하나를 ECS 서비스 하나로 올리고, 태스크 하나가 컨트롤러(`api` 모듈)·스케줄러와 Kafka 소비자(`worker` 모듈)를 모두 돌립니다. 역할을 고르는 Spring 프로필은 없습니다([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)). **모든 서비스는 2대 이상, 2 AZ에 나눠 올립니다.**

| 서비스 | 한 태스크가 하는 일 | 최소 개수(이중화 하한, 부하에 따라 늘림) | 이유 |
|---|---|---|---|
| order | 결제·주문·상품 API, 내부 읽기 API, [릴레이](README.md#2-용어--이-문서들에-자주-나오는-말) 3종, [대사](README.md#2-용어--이-문서들에-자주-나오는-말)·만료·보류 취소·사건 정리, 쿠폰 결과 소비자 | 2 | 릴레이는 [임대](README.md#2-용어--이-문서들에-자주-나오는-말)로 나누고 대사류는 ShedLock이라 태스크를 늘려도 일이 겹치지 않음. 소비자는 2대여야 한 대가 내려가도 이어받음 |
| coupon | 발급·할인 조회·사용 예약·선착순 접수, 명령 소비자, 선착순 소비자, 입장 배치, 재발행 배치 | 2 | 입장(1초)·재발행(30초)·정리 배치는 ShedLock(MySQL)이라 여러 대여도 한 곳만 돎. 입장 배치가 겹치면 입장 속도가 태스크 수만큼 곱해짐 |
| catalog | 검색·인기 API, 색인·랭킹 소비자, 재색인·재구축·스냅샷 갱신 | 2 | 재색인은 ShedLock 임대 하나 + 새 인덱스 이중 쓰기라 몇 대여도 맞음([ADR 0010](../adr/0010-reindex-with-multiple-workers.md)). 스냅샷 갱신은 ShedLock(랭킹 Redis) 임대로 주기당 한 곳만 집계하고, 집계가 모두 멈추면 낡은 값을 최대 60초 준 뒤 503 |
| notification | 알림 API, 주문 사건 소비자, 발송·정리 배치 | 2 | 발송은 행마다 임대 토큰, 정리는 ShedLock이라 2대가 겹치지 않음 |
| display | 편집·조회 API, 다가오는 기획전 예열 배치 | 상시 2, 롤링 `maximumPercent` 150%(추가 1대), 오토스케일 상한 2 | 정상 2대를 유지하며 교체하려면 추가 1대의 여유가 필요함. 아래 「display 롤링」 |
| user·gateway | HTTP만(스케줄러·소비자 없음) | 각 2(AZ마다 1) | user는 모든 서비스의 [JWKS](README.md#2-용어--이-문서들에-자주-나오는-말) 원천 |

**HTTP와 배치를 따로 늘려야 할 때 `[판단]`.** 한 태스크에서 배치·소비자가 API와 CPU·메모리·DB 풀을 다투는 것이 측정으로 보이면, 그 서비스만 실행 모듈을 `boot-api`(`api` 모듈만 조립)와 `boot-worker`(`worker` 모듈만 조립)로 나누고 ECS 서비스도 둘로 나눕니다. 컨트롤러와 소비자가 이미 다른 Gradle 모듈이라 새 실행 모듈과 설정 분리만 하면 되고 코드는 옮기지 않습니다. 그때까지는 서비스당 ECS 서비스 하나라 배포·Service Connect·대수 관리가 단순합니다.

**태스크가 1대여도 겹칩니다 `[판단]`.** ECS 롤링 배포의 기본값은 `minimumHealthyPercent` 100%·`maximumPercent` 200%라 새 태스크를 먼저 띄우고 옛 태스크를 내립니다(출처 26·27). 그래서 태스크가 1대여도 배포 중에는 두 태스크가 잠깐 같이 돌고, 모든 상시 배치와 소비자는 이미 「2대 이상이 동시에 돈다」를 전제로 ShedLock·임대·멱등으로 짜여 있습니다([아키텍처 규칙](../../.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)). 락은 중복 실행을 막을 뿐 내려간 태스크 대신 일해 주지 않으므로, 소비와 배치가 끊기지 않으려면 2대에서 시작합니다. 새 상시 배치는 이 전제로 락이나 임대를 둡니다. 예외는 display의 기획전 예열(10초) 하나입니다. 태스크마다 자기 로컬 캐시를 채우는 일이라 락 없이 모든 태스크에서 돌고, 공유 Redis에는 더 큰 버전만 덮는 Lua로 쓰므로 겹쳐도 같은 값을 다시 쓸 뿐입니다([전시 읽기의 장애 대응](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응)).

**소비 지연으로는 태스크를 늘리지 않습니다 `[판단]`.** 소비 지연(앱이 내는 `kafka_consumer_fetch_manager_records_lag_max`, [모니터링](../../infra/monitoring/README.md))은 태스크를 늘리는 신호가 아니라 알림으로만 쓰고, 태스크 수는 HTTP 부하(CPU·요청 지연)로 정합니다. 한 그룹 안에서 파티션 하나는 소비자 하나에게만 가므로 파티션보다 많은 소비자는 놉니다(출처 32). 리스너가 모두 `concurrency = 3`이라 2대면 이미 소비자 6개가 파티션 3개를 나눠 가지므로, 태스크를 3대로 늘려도 일하는 소비자는 그룹마다 여전히 3개입니다(기본 할당 전략에서는 새 소비자가 파티션을 받고 기존 소비자가 놀게 될 수도 있어 누가 노는지는 정해지지 않음). 처리량은 그대로이고 리밸런스(처리 지연·중복, 출처 B5)만 더해져 그동안 지연이 늡니다. 태스크 하나가 HTTP와 소비를 같이 하므로 HTTP 부하로 태스크를 늘릴 때도 같은 리밸런스가 생기고, 늘어난 소비자는 놉니다. 그 비용이 커지면 위 「HTTP와 배치를 따로 늘려야 할 때」처럼 실행 모듈을 나눕니다. 스케줄 배치도 락으로 한 곳만 돌아 태스크를 늘려도 빨라지지 않습니다. MSK도 소비자 수를 파티션 수 이상으로 두라고 하되 처리량이 낮은 토픽은 적게 둬도 된다고 합니다(출처 31). 처리량이 모자라면 파티션 수를 늘리고, 그때 `태스크 수 × concurrency ≥ 파티션 수`를 유지합니다(파티션을 늘릴 때의 주의는 3.1). MSK 문서의 클라이언트 권장(출처 31) 중 `group.instance.id`에 태스크 ID, `session.timeout.ms` 60초, `client.rack`에 AZ ID는 앱이 아직 설정하지 않았고 올려서 정할 항목입니다. SIGTERM 종료 훅은 Spring Boot가 기본으로 등록하고 컨텍스트가 닫힐 때 리스너 컨테이너가 멈추므로, 올려서 볼 것은 SIGTERM이 JVM에 닿는지와 태스크 종료 제한 시간 안에 소비자가 멈추는지입니다.

**display 롤링 `[판단]`.** `minimumHealthyPercent` 100%, `maximumPercent` 150%로 두어 롤링 중 최대 3대(2의 150%, 내림)가 되게 합니다(출처 42). `maximumPercent` 100%로 두면 교체할 여유가 없습니다. `minimumHealthyPercent`도 100%면 옛 태스크를 내릴 수도 새 태스크를 띄울 수도 없어 배포가 나아가지 않고, 50%로 낮추면 하나를 먼저 내려 잠시 1대만 남으며, 어느 쪽이든 AZ 재균형을 쓸 수 없습니다(출처 24·27). 503 `PRODUCT_READ_BUSY`는 대수가 아니라 **같은 order 태스크에서 display용 동시 호출 칸이 찼을 때** 납니다. order 태스크 하나의 display 몫은 동시 2칸이고 display 한 대는 order를 동시에 1건만 부르므로(조립 전용 스레드 하나), 한 order 태스크에 display 호출이 동시에 3건 닿을 때 거절합니다. Service Connect 프록시는 부르는 태스크마다 따로 대상을 고르므로 order가 모두 정상이어도 display 호출이 한 order 태스크에 몰릴 수 있습니다. 그래서 대수 계약은 합산 용량(`(O − 1) × display-concurrency`)이 아니라 최악의 몰림 기준인 `D_peak ≤ display-concurrency`(`D_peak` = 오토스케일 상한 + 롤링 추가 태스크)입니다. 롤링 3대(`D_peak` 3)는 기본 몫 2칸을 넘으므로 운영에서는 `commerce.product-read.display-concurrency`를 3으로 올리고(읽기 동시 실행 합 16 < DB 풀 20) `hikaricp.connections.pending`과 `display_order_lookups_total{result="busy"}`를 롤링 시험에서 봅니다. 넘쳐도 display는 카드 기한(120초) 안에서 낡은 카드를 씁니다.

**스케줄 배치는 서비스 태스크 안에서 락으로 돌립니다 `[판단]`.** 비교한 방식은 아래와 같습니다. 통계는 없고, 어느 쪽이 더 흔한지는 조사한 회사 글에 근거한 추정입니다.

| 방식 | 맞는 일 | 근거 | 약점 | 이 저장소 |
|---|---|---|---|---|
| 상시 태스크 + ShedLock·임대 | 1초~1시간 주기의 반복 배치 | ShedLock은 스케줄러가 아니라 락이고(출처 33), 우아한형제들은 작업 선점은 Redis 락·복구 스케줄러는 ShedLock으로 둠(출처 B1) | 락 쥔 태스크가 죽으면 `lockAtMostFor`가 지날 때까지 멈추고, 리더 선출식은 0명이거나 2명일 수 있어 멱등 설계가 필요함(출처 36) | 지금 전부(order 대사·만료·정리, coupon 입장·재발행·정리, catalog 스냅샷·재색인, notification 정리) |
| EventBridge Scheduler → ECS RunTask | 분~일 주기의 무겁거나 실행마다 격리할 배치 | 정밀도 60초·rate 최소 단위 분(출처 28), 전달은 at-least-once(출처 29), ECS 작업 실행 연결(출처 30) | 1초·5초·10초 주기는 못 하고, 겹침 방지는 문서에서 못 찾아 락·멱등이 여전히 필요하며, 독립 태스크는 Fargate 교체 때 자동으로 살아나지 않음(출처 26) | 안 씀(후보: 일일 정산 대사, 전량 재색인) |
| Step Functions Standard · AWS Batch | 다단계 재시도·감사 · 큰 처리량·큐 | Standard는 exactly-once이고 같은 이름 실행은 겹쳐 시작하지 않음(출처 34), Batch는 몇 초짜리 잡에 부적합하고 3~5분 단위로 묶으라고 함(출처 35) | 상태 전이 과금·배치 오버헤드 `[판단]` | 안 씀 |

- **긴 배치는 지금 서비스 태스크에 남깁니다.** 일일 정산 대사(cron 07:00 KST, 놓친 날은 다음 실행이 최대 며칠 치를 따라잡음)와 전량 재색인이 해당합니다. API·소비자와 CPU·메모리를 다투거나 `lockAtMostFor`를 넘겨 다른 태스크의 같은 배치를 못 막게 될 때만 EventBridge Scheduler → ECS RunTask로 옮깁니다. 그러려면 한 번 실행하고 끝나는 진입점(지금은 `@Scheduled`)이 새로 필요합니다. order·coupon·notification은 `KeepAliveLockProvider`가 실행 중인 잠금을 연장하므로 `lockAtMostFor`가 실행 시간의 상한이 아니라 태스크가 죽었을 때 풀리는 시간입니다. catalog는 연장 없는 `RedisLockProvider`라 전량 재색인의 잠금은 `lockAtMostFor` = `stale-building-after`(1시간)에 풀리고, 그보다 오래 걸리면 다른 태스크가 같은 재색인을 시작할 수 있습니다(만드는 중 인덱스도 같은 시간에 낡은 것으로 풀림, [ADR 0010](../adr/0010-reindex-with-multiple-workers.md)).
- **초 단위 배치는 옮길 수 없습니다.** EventBridge Scheduler는 정밀도가 60초라 입장 배치(1초)·만료·보류 취소·결제 대사(10초)·스냅샷(5초)은 서비스 태스크 안에 둡니다.
- **둘 중 어느 쪽이든 락·멱등은 남습니다.** 사례도 같습니다: 카카오페이는 5분 스케줄러를 여러 대 두는 안을 복잡하고 송금 서버 부하가 커서 기각했고(출처 B2), 토스페이먼츠는 K8s CronJob이 같은 배치를 두 번 돌려 정확히 한 번이 필요해 Jenkins를 골랐고(출처 B3), Slack은 리더 선출로 pod 하나만 스케줄하고 실행 기록 테이블로 겹침을 막았습니다(출처 B4).

**서비스 사이 호출: ECS Service Connect `[판단]`.** 근거와 대안 비교는 [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md)입니다. Cloud Map 네임스페이스 하나(예: `commerce`)에 아래 ECS 서비스를 모두 넣습니다. 서비스는 네임스페이스 하나에만 속하고, 부르는 서비스의 네임스페이스에는 그가 부를 서버가 모두 들어 있어야 합니다(출처 14·16). 앱 코드와 모양은 그대로이고 **설정 주소만** 바뀝니다.

| ECS 서비스 | 유형(출처 14) | 받는 이름(엔드포인트) | 이 서비스가 부르는 곳 |
|---|---|---|---|
| gateway | client(ALB가 받음) | 없음 | user·order·coupon·notification·catalog·display |
| user | client-server | `http://user:8083` | – |
| order | client-server | `http://order:8080` | coupon(할인 조회·사용 예약), user(JWKS) |
| coupon | client-server | `http://coupon:8081` | user(JWKS) |
| notification | client-server | `http://notification:8082` | user(JWKS, 메일 수신 주소 조회 `/internal/v1/users/{userId}/email`) |
| catalog | client-server | `http://catalog:8084` | order(`/internal/**`, 재색인·랭킹 재구축 포함) |
| display | client-server | `http://display:8085` | order(`/internal/**`), user(JWKS) |

엔드포인트 포트는 컨테이너 포트와 같게 두어 로컬 기본 포트와 맞춥니다 `[판단]`. 앱 설정 키는 아래와 같고 값만 바꿉니다(환경변수 이름은 Spring 규칙대로 키에서 만듭니다).

| 호출 | 설정 키 | 로컬 기본 | ECS 값 예 |
|---|---|---|---|
| gateway → 서비스 6개 | `gateway.upstream.<서비스>`(`GATEWAY_UPSTREAM_<서비스>`) | `http://localhost:<포트>` | `http://order:8080` |
| order → coupon | `commerce.coupon-base-url` | `http://localhost:8081` | `http://coupon:8081` |
| catalog → order | `catalog.order.base-url`, `catalog.ranking.order.base-url` | `http://localhost:8080` | `http://order:8080` |
| display → order | `display.order.base-url` | `http://localhost:8080` | `http://order:8080` |
| notification → user(메일 주소) | `notification.mail.user-base-url`(`USER_BASE_URL`) | `http://localhost:8083` | `http://user:8083` |
| order·coupon·notification·display → user | `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | `http://localhost:8083/.well-known/jwks.json` | `http://user:8083/.well-known/jwks.json` |

Service Connect를 구성할 때는 다음 항목을 확인합니다. 대안과 비용 비교는 [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md)에 있습니다.

- **자원과 접근 경로.** 제안한 배치에서는 태스크 14개에 모두 프록시가 붙습니다. 태스크당 256 CPU 단위와 64 MiB를 더하면 총 3.5 vCPU·896 MiB입니다(출처 14·15). 같은 네임스페이스에 참여한 서비스만 이름으로 접근하므로 외부 부하 도구는 ALB를 거칩니다.
- **배포 순서.** 요청을 받는 서비스를 먼저 배포하고, 이름이 바뀌면 호출하는 서비스도 다시 배포합니다. 새 태스크가 트래픽을 받을 시점을 정하려면 essential 컨테이너에 헬스 체크가 필요합니다(출처 15·16).
- **프로토콜과 제한 시간.** 고객에서 ALB까지는 HTTPS·HTTP/2, 내부 구간은 HTTP/1.1을 사용하도록 설계했습니다. 포트 매핑에 `appProtocol: http`를 지정하고 프록시의 요청 제한 시간을 gateway의 `response-timeout`(30초) 이상으로 맞춥니다. 기본값은 15초이며, 배포 후 `appProtocol`을 바꾸려면 서비스를 다시 생성해야 합니다(출처 15·38·39).
- **라우팅과 재시도.** 프록시는 최근 연결에 실패한 태스크를 피하고 다른 태스크에 연결을 재시도합니다. 결제 승인 POST에 5xx 재시도가 생기는지는 배포 검증 항목입니다(출처 15). 두 AZ에 서비스당 태스크 2개를 둔 구성은 같은 AZ 우선 라우팅 요건을 충족하지 않습니다(출처 17).

## 3. 로컬과 다른 점·모호함 — 막는 곳은 PG·헬스 체크·MSK·이미지·비밀·Aurora

상태는 AWS 쪽 이야기입니다. 「지원 확인」은 공식 문서에서 지원을 확인한 것(출처 N)이고, 「미확인」은 AWS에 올려 보지 않았거나 문서를 열지 않아 TLS·권한·연결·동작을 모르는 것입니다. 마지막 열은 [ADR 0006](../adr/0006-aws-compute-ecs-fargate.md)을 `accepted`로 올리는 조건(order api 하나를 Fargate에 올려 Aurora·MSK에 붙이고 응답함)을 하려면 먼저 풀어야 하는가입니다.

| 무엇 | 지금(로컬) | AWS에서 | 상태 | ADR 0006 `accepted`를 막나 |
|---|---|---|---|---|
| 결제·거래 메일 | 토스페이먼츠와 Amazon SES의 HTTP 클라이언트를 사용합니다. 로컬 데모와 E2E는 모의 서버에 연결합니다. | 실서비스 연결에는 제공자 자격 증명, 검증된 발신 도메인과 실제 서비스 주소가 필요합니다. [결제](../payment-provider.md) · [거래 메일](../notification-provider.md) | 실제 계정 미검증 | 예 |
| 헬스 체크·지표 | `/actuator/health`가 노출 목록(`include: prometheus`)에 없고 접근 기본값이 `none`, 관리 포트 기본값이 `-1`이라 ALB·ECS 헬스 체크 경로가 없어 보입니다(보안 설정은 `/actuator/health/**`를 열어 둠, 기동 안 해 봄). 지표는 인수(`--management.server.port`)로 켠 관리 포트에만 열리고(바인딩 주소는 local 프로필만 루프백) Alertmanager가 없습니다. | 헬스 경로와 수집 방식을 정합니다([모니터링](../../infra/monitoring/README.md)). **운영에서는 관리 포트가 수집기의 보안 그룹에서만 닿아야 합니다.** 앱에는 주소 검사가 없고 `prometheus` 하나만 노출하는 접근 설정만 남아 있어서, 보안 그룹이 열리면 지표가 그대로 보입니다. 수집기를 사이드카로 둘지 별도 수집기로 둘지, 알림 경로는 미정입니다. Service Connect도 essential 컨테이너의 헬스 체크가 있어야 새 태스크가 바로 트래픽을 받습니다(출처 16). | AMP·AMG 서울 지원 확인(출처 12·13), 헬스 경로·수집 방식 미확인 | 예 |
| Kafka(MSK) | `localhost:9092`, 인증·TLS 설정이 없고 토픽은 `local`·`test` 프로필의 `KafkaTopicConfig`가 파티션 3·복제 수 1로 만들어 브로커 2대여도 복제본이 없습니다(`acks=all`은 그대로). | MSK Provisioned(Kafka 4.1.x)가 기본값 `[판단]`이고 접속 주소·TLS·IAM 접근 제어([ADR 0008](../adr/0008-broker-auth-instead-of-message-signing.md): 서비스 역할마다 토픽 권한)를 더합니다. 토픽은 앱이 아니라 IaC가 만들고 복제 수·보존은 아래 3.1 표를 따릅니다. Serverless에서 멱등 프로듀서·소비 그룹이 되는지와 접속 인증 방식은 확인 못 했고 소비 시험(`ProductIndexingIT` 등)으로 확인합니다. | 지원 확인(출처 3·4), 동작 미확인 | 예 |
| 이미지·배포 정의 | 컨테이너 이미지 정의(Dockerfile)·CI·배포 정의가 없고 `./gradlew`·jar를 직접 실행합니다. | 이미지를 만들어 ECR에 올리고 ECS 서비스로 정의합니다(Dockerfile·CI 신설). | 미확인 | 예 |
| 비밀·로그 | `local` 프로필 yml에만 DB `root`/`root`(환경변수 `<서비스>_DB_USERNAME`·`_PASSWORD`의 기본값)와 고정 서비스 토큰(`local-internal-service-token`)이 있고, 기본 설정은 DB 계정을 환경변수(`SPRING_DATASOURCE_USERNAME`·`_PASSWORD`)로 받으며, 앱은 환경변수·콘솔 로그만 씁니다. | Secrets Manager 값으로 덮어쓰고 콘솔 로그를 CloudWatch Logs로 보냅니다. ECS에서 비밀·로그를 어떻게 연결하는지 공식 문서를 열지 않았습니다. | 미확인 | 예 |
| Aurora MySQL·스키마 변경 | 시험은 `mysql:8.4.13.1`이고 ngram FULLTEXT(`products.name`, `V1__init.sql`에 있어 Flyway가 기동 때 만남)·`REPEATABLE READ` 읽기 스냅샷에 기댑니다. 배치 잠금은 세션 잠금(`GET_LOCK`)이 아니라 ShedLock의 `shedlock` 테이블이라 RDS Proxy의 세션 고정을 일으키지 않습니다. 배포 전이라 `V1__init.sql`을 직접 고칩니다. | Aurora MySQL 8.4 호환 버전이 있고 클러스터 하나에 스키마 5개를 둡니다(격리가 약함). 두 기능이 Aurora에서 같은지는 확인 못 했고(`ProductReadSnapshotIT` 등을 Aurora에서 실행), 한 번 배포하면 Flyway 체크섬 때문에 `V2` 이상을 추가해야 합니다([규칙](../../.claude/rules/architecture.md#트랜잭션과-영속성)). | 지원 확인(출처 10), 동작 호환 미확인 | 예 |
| Redis(ElastiCache) | 랭킹 Lua가 임시 키를 스크립트 안에서 만들어 클러스터 슬롯을 보장하지 못해 단일 노드를 전제하고(`apply.lua` 머리 주석), 대기열 Lua는 `HPEXPIREAT ... FIELDS`(해시 필드 만료)를 씁니다(`RedisWaitingRoom.kt`). 접속 설정은 host·port·타임아웃뿐(비밀번호·TLS 항목 없음)이고 시험은 Valkey 9.0.8로 통과했으며 `WaitingRoomIT`는 필드가 실제로 사라지는 것까지 봅니다. | 노드 기반·클러스터 모드 끔 ElastiCache Valkey 9.0 셋으로 둡니다(해시 필드 만료는 Valkey 9.0부터라 Redis OSS는 못 쓰고, Serverless는 클러스터 모드 전용이라 랭킹의 단일 노드 전제와 충돌하며 `RankingRedisGuard`가 클러스터·센티넬을 거절). 접속 TLS·권한과 실제 ElastiCache에서의 동작은 확인 못 했습니다. | 지원 확인(출처 5~7), TLS·권한·동작 미확인 | 아니오 |
| OpenSearch·nori | 시험 서버를 3.9.0으로 맞췄고 클라이언트 `opensearch-java` 3.10.0은 그대로 둡니다. 당시 3.9.0 nori 이미지에서 클라이언트 연결과 분석기 동작을 확인했습니다. 지금은 `OpenSearchNoriImageIT`로 이미지의 플러그인을 확인하고, `ProductIndexMappingIT`·`ProductIndexingIT`·`ReindexProductsServiceIT`로 실제 상품 분석기·색인·별칭 전환을 검증합니다. | 지원 목록에 3.9가 있고 Nori Analysis는 최소 1.3부터 지원하는 선택 플러그인입니다. 도메인에 nori 패키지를 연결하는 방법과 연결 후 분석기 동작은 아직 확인하지 못했습니다. 연결이나 분석기 사용이 어려우면 직접 운영(ECS·EC2)을 검토합니다. | 지원 확인(출처 8·9), 연결·동작 미확인 | 아니오 |
| gateway·서비스 사이 주소 | gateway는 서비스마다 주소 하나(`gateway.upstream.<서비스>`, 기본 `http://localhost:포트`)로 보내고 `jwk-set-uri`·`coupon-base-url`·`display.order.base-url`·`catalog.order.base-url`도 로컬 주소입니다. 앱에 디스커버리·`lb://`는 없습니다. 요청 제한 키는 기본이 접속 주소이고 `commerce.rate-limit.trusted-proxy-hops`를 주면 `X-Forwarded-For`에서 센 주소입니다(`KeyResolver`). | 이 주소들을 Service Connect 이름으로 바꿉니다(2절 「서비스 사이 호출」). 서비스 사이 호출과 JWKS를 TLS 위에서만 받으려면 Service Connect TLS(AWS Private CA, 프록시 사이만 암호화, 출처 18)를 켭니다 `[판단]`. gateway 인입을 ALB에서만 받게 하고 ALB의 `X-Forwarded-For` 처리가 `append`(기본)인 단일 홉 구성이면 `commerce.rate-limit.trusted-proxy-hops=1`을 줍니다. 이 값은 신뢰하는 프록시 홉 수이지 ALB 노드 수가 아니고, `append`는 ALB가 본 접속 주소를 헤더 오른쪽에 덧붙이므로 클라이언트가 헤더를 위조해도 오른쪽 첫 값은 ALB가 본 주소입니다(출처 41). 기본값 0에서는 헤더를 읽지 않고 접속 주소를 키로 쓰는데, ALB는 활성 AZ마다 노드를 두고 노드의 사설 주소로 gateway를 부르므로(출처 40) 고객별 제한이 아니라 ALB 노드 주소별 제한이 됩니다([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)). 주소 단위의 거친 제한은 ALB에 붙인 AWS WAF 속도 기반 규칙이 맡습니다(WAF가 전달 IP 헤더 기준으로도 집계하는지는 확인 못 했고 ALB 연결 뒤 동작도 미확인). | Service Connect 구성·동작 방식 지원 확인(출처 14~16), 이름 해석·타임아웃·재시도·TLS 동작은 올려 보지 않아 미확인 | 아니오 |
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
- **`order-events` 파티션을 늘리면 랭킹은 다음 정시 재구축까지 어긋납니다.** 랭킹 그룹 `catalog-ranking`만 첫 오프셋이 `latest`라([전송 계약](../../.claude/rules/architecture-messaging.md#현재-전송-계약) 「인기 순위」), 생산자가 새 파티션에 먼저 쓰기 시작한 뒤 소비 그룹이 메타데이터를 다시 읽고(`metadata.max.age.ms` 기본 5분 주기) 리밸런스로 새 파티션을 받기까지의 사건을 건너뜁니다. 기존 파티션은 커밋 오프셋이 있어 영향이 없습니다. 건너뛴 결제는 덜 세고, 이미 센 판매의 취소를 건너뛰면 더 셉니다. 재구축은 수동 실행 진입점이 없고 30초마다 「마지막 재구축 뒤 1시간이 지났나」만 보므로(`RebuildRankingScheduler`, `requireDue = true`), 증설 직후 바로 돌릴 수 없고 최대 1시간 뒤 재구축이 바로잡습니다. 트래픽이 적은 시간에 늘리는 것이 가장 싼 완화입니다. 다른 소비자는 `earliest`이고 정확성이 순서에 기대지 않아(쿠폰 명령은 선행 상태 검사, 상품은 `version`, 발급은 한도 조건부 증가·`UNIQUE`) 한도·중복·최종 상태는 같습니다. 순서가 바뀌어 달라지는 것은 둘입니다: 알림은 전환 순간 같은 주문의 알림 순서가, 선착순 발급은 Redis가 한도보다 많이 접수한 드문 경우에 누가 마지막 자리를 받는지가 바뀔 수 있습니다.
- **복제 3·`min.insync.replicas` 2는 브로커가 3대 이상이어야 합니다.** 이 문서의 기본 배치(2 AZ, AZ당 1대)에서는 만들 수 없으므로 3 AZ로 올리거나, 2대로 둔다면 복제 2·`min.insync.replicas` 1로 낮추고 내구성이 줄어든다는 것을 받아들여야 합니다. 이 결정은 아직 하지 않았습니다.
- 프로듀서는 `acks=all`이라 `min.insync.replicas` 2에서는 복제본 한 대가 내려가도 쓰기가 계속되고 두 대가 내려가면 쓰기가 실패합니다. outbox 릴레이는 실패한 발행을 다시 시도하므로 데이터는 잃지 않습니다.

## 4. 출처 — AWS 공식 문서와 라이브러리 문서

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
| 14 | [Service Connect](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect.html) | 네임스페이스·client·client-server 개념, 서비스는 네임스페이스 하나에만 속함, 같은 네임스페이스 밖 앱은 이름을 풀지 못함, 추가 요금 없이 태스크 자원을 나눠 씀 | 2절 서비스 사이 호출, 3절 |
| 15 | [Service Connect 구성요소](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect-concepts-deploy.html) | 프록시 사이드카 자원 권장, 라운드 로빈·outlier detection·연결 재시도 2회·요청 타임아웃 기본 15초, 기존 태스크는 새 엔드포인트를 못 풂(재배포 필요), 프록시가 컨테이너 포트로 받음 | 1절 보안 그룹, 2절 서비스 사이 호출 |
| 16 | [Service Connect 구성 개요](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect-concepts.html) | client는 서버가 모두 든 네임스페이스에 가입, 서버는 포트에 이름을 붙임, 초기 헬스 체크(`UNKNOWN`은 최대 8분 뒤 트래픽) | 2절 서비스 사이 호출, 3절 |
| 17 | [Service Connect 같은 AZ 라우팅](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect-zone-aware-routing.html) | 기본으로 켜져 있고 엔드포인트가 AZ 수의 2배 미만이면 라운드 로빈으로 돌아감 | 2절 서비스 사이 호출 |
| 18 | [Service Connect TLS](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect-tls.html) | AWS Private CA 인증서로 Service Connect 서비스 사이를 TLS 1.3으로 암호화하고 프록시를 지나는 트래픽만 암호화한다. `awsvpc`만 지원 | 3절 |
| 19 | [ECS 서비스 상호 연결](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/interconnecting-services.html) | 로드밸런서 없이 서비스끼리 잇는 방법으로 Service Connect(권장)·서비스 디스커버리(Cloud Map DNS)·VPC Lattice가 있고, DNS 방식은 재시도·장애 처리를 앱이 해야 한다 | [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md) |
| 20 | [ECS 서비스 디스커버리](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-discovery.html) | Cloud Map DNS 기반, 요금은 Route 53·Cloud Map 쪽, 헬스 체크가 안 통과한 태스크는 DNS에서 빠짐 | [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md) |
| 21 | [ECS와 VPC Lattice](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs-vpc-lattice.html) | 태스크를 VPC Lattice 대상 그룹에 등록해 클러스터·VPC·계정을 넘는 연결, IAM 인증 정책, 경로·헤더 기반 라우팅을 얻는다 | [ADR 0009](../adr/0009-ecs-service-connect-for-internal-calls.md) |
| 22 | [안정성 원칙 REL10-BP01](https://docs.aws.amazon.com/wellarchitected/latest/reliability-pillar/rel_fault_isolation_multiaz_region_system.html) | 프로덕션 워크로드는 컴퓨트(Fargate 포함)를 최소 2개 AZ에 분산하라고 권한다 | 1절 태스크 수 |
| 23 | [ECS 용량과 가용성](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/capacity-availability-best-practice.html) | AZ 하나를 잃어도 용량을 유지하려면 2 AZ는 정상 필요량의 2배, 3 AZ는 1.5배를 둔다 | 1절 태스크 수 |
| 24 | [ECS 서비스 AZ 재균형](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-rebalancing.html) | AZ마다 태스크가 최소 1개 있어야 하고 `maximumPercent` 100%에서는 쓸 수 없다 | 1절 태스크 수, 2절 display 롤링 |
| 25 | [ECS 태스크 배치](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task-placement.html) | Fargate는 서비스 태스크를 AZ에 best-effort로 분산한다 | 1절 태스크 수 |
| 26 | [ECS 태스크 유지보수](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task-maintenance.html) | 서비스의 태스크는 자동 교체되고 독립 태스크는 교체되지 않으며, 롤링 배포 기본 `maximumPercent`는 200%다 | 2절 태스크 겹침, 스케줄 배치 |
| 27 | [ECS 서비스 정의 매개변수](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service_definition_parameters.html) | `minimumHealthyPercent`·`maximumPercent`의 기본값과 동작 | 2절 태스크 겹침, display 롤링 |
| 28 | [EventBridge Scheduler 일정 유형](https://docs.aws.amazon.com/scheduler/latest/UserGuide/schedule-types.html) | 정밀도 60초, `rate` 식의 최소 단위는 분이다 | 2절 스케줄 배치 |
| 29 | [EventBridge Scheduler란](https://docs.aws.amazon.com/scheduler/latest/UserGuide/what-is-scheduler.html) | 호출 전달은 at-least-once다 | 2절 스케줄 배치 |
| 30 | [ECS 예약 태스크](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/scheduled_tasks.html) | EventBridge Scheduler로 ECS 태스크를 실행하는 방법 | 2절 스케줄 배치 |
| 31 | [MSK 클라이언트 모범 사례](https://docs.aws.amazon.com/msk/latest/developerguide/bestpractices-kafka-client.html) | 소비자 수를 파티션 수 이상으로 권하되 처리량이 낮은 토픽은 적게 둬도 된다. 권장 설정은 `group.instance.id`(태스크 ID)·SIGTERM 종료 훅·`session.timeout.ms` 60초·`client.rack`(AZ ID) | 2절 오토스케일 |
| 32 | [Kafka KafkaConsumer](https://kafka.apache.org/44/javadoc/org/apache/kafka/clients/consumer/KafkaConsumer.html), [Kafka 2.0 distribution](https://kafka.apache.org/20/implementation/distribution/) | 한 그룹 안에서 파티션은 소비자 하나에게만 가고 파티션보다 많은 소비자는 논다(초과 문장은 2.0 문서) | 2절 오토스케일 |
| 33 | [ShedLock(GitHub)](https://github.com/lukas-krecan/ShedLock) | 락일 뿐 스케줄러가 아니다. `lockAtMostFor`·`lockAtLeastFor`의 의미 | 2절 스케줄 배치 |
| 34 | [Step Functions 워크플로 유형](https://docs.aws.amazon.com/step-functions/latest/dg/choosing-workflow-type.html) | Standard는 exactly-once이고 같은 이름의 실행이 진행 중이면 새로 시작하지 않는다 | 2절 스케줄 배치 |
| 35 | [AWS Batch 모범 사례](https://docs.aws.amazon.com/batch/latest/userguide/bestpractice1.html) | 몇 초짜리 잡은 Batch에 부적합하고 3~5분 단위로 묶으라고 한다 | 2절 스케줄 배치 |
| 36 | [분산 시스템의 리더 선출](https://builder.aws.com/content/3Ev0vH0hfkcUizISUWYTvHibtcp/leader-election-in-distributed-systems) | 리더 선출은 최후 수단이고 리더가 0명이거나 2명일 수 있어 멱등 설계를 권한다(옛 aws.amazon.com 주소에서 넘어온 페이지) | 2절 스케줄 배치 |
| 37 | [ECS 태스크 실행 역할](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task_execution_IAM_role.html) | 실행 역할은 ECS 컨테이너·Fargate 에이전트가 ECR 이미지 받기·CloudWatch Logs 전송·Secrets Manager 값 주입에 쓰며 그 자격 증명은 태스크의 컨테이너가 직접 쓰지 못한다. 앱 코드가 쓰는 권한은 태스크 IAM 역할에 둔다 | 2절 IAM 역할 |
| 38 | [ECS PortMapping](https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_PortMapping.html) | `appProtocol`(`http`·`http2`·`grpc`)은 Service Connect에만 적용되고 생략하면 TCP이며, Service Connect 서비스에서는 바꾸려면 삭제 후 재배포가 필요하다 | 2절 타임아웃 |
| 39 | [ECS TimeoutConfiguration](https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_TimeoutConfiguration.html) | `perRequestTimeoutSeconds`는 `appProtocol`이 TCP가 아닐 때만 줄 수 있고 TCP는 `idleTimeoutSeconds`만 허용한다. 유휴 타임아웃 기본은 HTTP 계열 5분·TCP 1시간 | 2절 타임아웃 |
| 40 | [Elastic Load Balancing 동작](https://docs.aws.amazon.com/elasticloadbalancing/latest/userguide/how-elastic-load-balancing-works.html) | 활성 AZ마다 로드밸런서 노드가 생기고 노드가 대상의 사설 주소로 요청을 보낸다 | 3절 gateway·서비스 사이 주소 |
| 41 | [ALB의 X-Forwarded-For](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/x-forwarded-headers.html) | `routing.http.xff_header_processing.mode`는 `append`(기본)·`preserve`·`remove`이고 `append`는 요청에 이미 있는 헤더 오른쪽에 접속 주소를 덧붙인다 | 3절 gateway·서비스 사이 주소 |
| 42 | [ECS DeploymentConfiguration](https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_DeploymentConfiguration.html) | `maximumPercent`는 desiredCount 대비 배포 중 RUNNING·PENDING 상한(내림, 기본 200%), `minimumHealthyPercent`는 하한(올림, 기본 100%) | 2절 display 롤링 |

### 4.1 회사 기술블로그 — 스케줄 배치·소비자 사례(각 1곳 출처)

| # | 글 | 확인한 사실 |
|---|---|---|
| B1 | [우아한형제들(엑셀 비동기 처리)](https://techblog.woowahan.com/23625/) | API와 worker를 나누고 Kafka 대신 RDB 작업 큐를 썼다. 작업 선점은 Redis 락, 2분마다 도는 복구 스케줄러는 ShedLock이다. worker 10대 |
| B2 | [카카오페이(지연이체)](https://tech.kakaopay.com/post/ifkakao2024-delayed-transfer/) | 5분 스케줄러가 Kafka로 발행하고 소비자가 처리한다. 스케줄러를 여러 대 두는 안은 복잡하고 송금 서버 부하가 커서 기각했다. 파티션 3, 소비자 2대에서 3대로 늘렸다 |
| B3 | [토스페이먼츠(정산 배치)](https://toss.tech/article/payments-legacy-6) | K8s CronJob이 같은 배치를 두 번 돌려서 정확히 한 번이 필요해 Jenkins를 골랐다 |
| B4 | [Slack(cron 스크립트 실행)](https://slack.engineering/executing-cron-scripts-reliably-at-scale/) | 리더 선출로 pod 하나만 스케줄하고 실행은 잡 큐가 맡으며 실행 기록 테이블로 겹침을 막는다 |
| B5 | [우아한형제들(Kafka 소비자 수)](https://techblog.woowahan.com/20156/) | 소비자 수를 바꾸면 리밸런스가 나서 처리 지연이나 중복이 생긴다 |
