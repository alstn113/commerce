# commerce — 장바구니에서 쿠폰 결제·취소까지, 상품 검색과 인기 순위

> **학습용 프로젝트입니다.** 실사용자는 없고, 대규모 트래픽 커머스를 가정해 부분부분 만들며 배우는 저장소입니다. 트래픽 수치는 [가정](docs/traffic-assumptions.md)이고, 측정값은 노트북 1대에서 잰 [부하 시험](tests/load/README.md) 결과입니다. 결제는 가짜 PG이고, 설정에 들어 있는 고정 서비스 토큰·DB 계정과 Grafana 익명 조회는 로컬 실험용입니다. 구현과 설계 리뷰에 AI 코딩 도구를 썼고, 결정과 근거는 [ADR](docs/adr/)에 남겼습니다. 외부 기여는 받지 않습니다. 라이선스는 [MIT](LICENSE)입니다.

주문·쿠폰·알림·사용자·catalog·display와 앞문 gateway까지 일곱 서비스로 이루어진 작은 커머스입니다. 결제는 토스페이먼츠 승인 API 모양의 가짜 PG이고, catalog는 DB 없이 상품 검색(OpenSearch)과 인기 순위(Redis)만 맡는 읽기 전용 서비스입니다. 아래는 주문·결제 중심의 요약이고, display까지 모든 서비스·저장소·토픽을 담은 구성도는 [02-containers](docs/architecture/02-containers.md)입니다.

```
클라이언트 ──▶ gateway(8000: 라우팅, Redis 요청 제한, /internal 미노출)
                ├─▶ user-service ──JWT(RS256, JWKS 공개)
                ├─▶ order-service ──HTTP reserve──▶ coupon-service
                │      outbox ──Kafka coupon-usage-commands──▶ coupon-service ──coupon-usage-results──▶ order
                │      order_events(사건)       각자 DB
                │      outbox ──Kafka product-events(상품 변경, 키 = productId)──▶ catalog-service
                ├─▶ coupon-service
                ├─▶ notification-service ◀──Kafka order-events(사건, 키 = orderId)── order-service
                └─▶ catalog-service(GET /api/v1/catalog/search, /api/v1/catalog/popular)
                       OpenSearch(상품 색인) · 랭킹 전용 Redis · Kafka order-events 소비 · order 내부 API(가격·판매 상태 재확인)
```

- 쿠폰 `reserve`는 동기 HTTP입니다. `confirm`·`release`·`restore`는 outbox 릴레이가 Kafka 명령(`coupon-usage-commands`)으로 보내고 쿠폰이 결과 사건(`coupon-usage-results`)으로 답합니다. 결과가 없으면 같은 명령을 재발행합니다. 확정 전 `restore`는 `RETRY` 결과로 미룹니다. 주문 사건도 Kafka로 보냅니다. [전송 계약](.claude/rules/architecture-messaging.md#현재-전송-계약)
- 상품 검색: 상품 원본과 쓰기는 order에 있고 catalog는 읽기만 합니다. 상품 변경이 `product-events`로 나가면 catalog가 nori 형태소 분석을 쓰는 OpenSearch 인덱스(`products-v<N>` + 별칭, 외부 버전)에 색인하고, 검색 응답은 order에서 가격·판매 상태를 다시 확인해 만듭니다(확인할 수 없으면 `verified=false`). OpenSearch 장애 때만 order 내부 검색으로 DB 폴백합니다. 전체 재색인은 worker 중 하나만(ShedLock) 새 인덱스를 채우고 그동안 모든 worker가 받은 변경을 새 인덱스에도 같이 쓴 뒤 별칭을 한 번에 바꿉니다.
- 구매 단위(SKU): 장바구니·주문·재고·가격은 `skuId` 기준이고 상품은 이름·옵션 축 이름·판매 상태·대표가(판매중 SKU 최저가)만 가집니다. 상품 상태는 `skus.product_status`에 같은 트랜잭션으로 복제해 주문이 SKU 행 하나로 판매 가능 여부와 재고를 판정하고, SKU 행은 모든 경로가 PK 오름차순으로만 잠급니다(관리자만 상품 행을 맨 앞에 잡음). 장바구니는 줄 50·줄당 100·전체 300개로 제한하고 사용자별 `carts` 행 잠금 아래에서 검사합니다. 설계와 근거는 [잠금 순서](.claude/rules/architecture.md#도메인-이벤트와-잠금-순서)입니다.
- 인기 순위: `order-events`의 결제·취소를 랭킹 전용 Redis의 1시간 버킷 24개에 Lua로 멱등 집계해 5초마다 TOP 스냅샷을 만들고(주기 재구축은 order의 판매 집계 내부 API) `GET /api/v1/catalog/popular`가 읽습니다.
- 핫 키: 인기 스냅샷은 읽기가 한 키에 몰립니다. 갱신은 worker의 5초 스케줄러만 하고 요청은 갱신하지 않아, 논리 만료(10초) 뒤에는 낡은 값을 받고(로컬 캐시 2초) 만든 지 60초가 지나면 503입니다. 낡은 스냅샷에 요청 200개가 몰려도 order 호출이 0번임을 `PopularSnapshotHotKeyIT`가 보입니다.
- 모니터링: 서비스 여섯 개가 Prometheus 지표를 관리 포트로 내고 SLO 6개·알림 4개·Grafana 대시보드 2장이 `infra/monitoring/`에 있습니다. [모니터링 안내](infra/monitoring/README.md), SLO 정의와 오류 예산 정책은 [07-slo](docs/architecture/07-slo.md)

목적은 "흐름에서 무엇이 실패하고 어떻게 맞추나"를 코드와 테스트로 보는 것입니다. 설계 이유는 `.claude/rules/`, 측정 결과는 `tests/load/README.md`에 있습니다.

## 실행

```bash
./gradlew spotlessCheck detekt test e2eTest   # JDK 25 툴체인
```

Docker가 켜져 있어야 합니다(Testcontainers MySQL 8.4, Kafka 4.1, Valkey 9.0 세 개(쿠폰용·랭킹용·전시용), OpenSearch 3.9). 이미지와 정확한 패치 태그는 `tests/images.properties` 한 곳에 있고 시험과 `tests/load` 스크립트가 같이 읽습니다(AWS 관리형 서비스가 지원하는 버전에 맞춤). OpenSearch는 nori 플러그인을 넣은 이미지를 처음 한 번 빌드하므로 인터넷이 필요합니다. 단위·통합·API 테스트는 각 서비스 모듈의 `src/test`에(앱 하나를 Testcontainers 위에 띄움), 서비스 jar를 모두 별도 프로세스로 띄우는 e2e와 경계 규칙 테스트는 `tests/system`에 있습니다.

이전 Flyway 이력이 있는 로컬 DB는 데이터를 보존하고, 통합한 `V1__init.sql`로 초기화할 빈 로컬 DB에 연결합니다. 주문서(`checkouts`·`checkout_items`, `orders.checkout_id`)를 더하느라 `V1__init.sql`이 다시 바뀌었으므로(Flyway 체크섬이 달라짐) 그 전에 만든 로컬 DB에는 붙지 않습니다. 기존 DB를 보존한 채 api·worker를 새 스키마의 빈 DB로 함께 옮깁니다.

## 데모 화면

gateway가 `local` 프로필일 때만 `/demo/`에서 쇼핑몰을 엽니다. 상품을 찾아 장바구니에 담고, 주문서에서 금액과 쿠폰을 확인한 뒤 테스트 카드로 결제할 수 있습니다. 결제 상태와 취소는 주문 내역에서 확인합니다. 계정 메뉴의 「내 정보 보기」는 이름·이메일·가입일을 보여 줍니다. 「상품」과 검색 결과는 catalog의 커서를 따라 12개씩 불러옵니다. 상단바에서 「개발 도구」 왼쪽의 「둘러보기」를 누르면 단계마다 다음 버튼이 강조됩니다. 강조된 곳을 직접 누르거나 안내 카드에서 같은 동작을 할 수 있습니다.

홈의 「쿠폰 모음」에서는 일반 쿠폰과 선착순 쿠폰을 카드에서 바로 받을 수 있습니다. 「쿠폰 받기」를 누르면 발급 상태를 창에 보여 주고, 발급이 끝나면 「쿠폰함으로 가기」로 할인 조건과 유효기간을 확인할 수 있습니다. 개발 도구의 「운영자 → 선착순 다시 시작」을 누르면 입력한 수량으로 새 이벤트를 만들고 같은 탭에서 해당 카드로 이동합니다. 수량은 같은 탭에서 마지막으로 성공한 값을 기억합니다. 선착순 쿠폰은 한 번 누르면 차례가 오는 대로 브라우저가 발급을 요청합니다. 대기열 참가, 순번 조회, 발급 요청, 결과 조회는 개발 도구의 요청 탭에서 확인할 수 있습니다.

상단 「관리자」에서는 상품 목록과 판매 상태를 관리합니다. 「개발 도구」에는 요청, 재고, 결제 결과, 운영자, 다른 사람들, 설정 탭이 있습니다. 요청을 펼치면 헤더와 요청·응답 본문을 따로 표시하고, JSON에는 들여쓰기를 적용합니다. 재고 탭에서는 SKU 수량을 확인하고 조정할 수 있습니다. 운영 도구는 별도 관리자 계정으로 요청합니다. 「다른 사람들 활동」을 켜면 테스트 고객이 실제 API로 구매하고 전시가 바뀝니다. 개발 도구는 데스크톱에서 폭을 조절할 수 있고, 폭 900px 미만에서는 오른쪽 서랍으로 열립니다. `local`이 아니면 `/demo/`는 404입니다.

```bash
# 1. 인프라(저장소 루트에서). OpenSearch는 nori 플러그인을 넣은 이미지를 한 번 빌드합니다(인터넷 필요)
. tests/images.properties
docker run -d --name demo-mysql -e MYSQL_ROOT_PASSWORD=root -p 3306:3306 "$MYSQL_IMAGE"
docker run -d --name demo-kafka -p 9092:9092 "$KAFKA_IMAGE"
docker run -d --name demo-redis -p 6379:6379 "$VALKEY_IMAGE"                                           # 쿠폰·gateway 요청 제한
docker run -d --name demo-redis-ranking -p 6380:6379 "$VALKEY_IMAGE" --maxmemory-policy noeviction    # catalog 랭킹
docker run -d --name demo-redis-display -p 6381:6379 "$VALKEY_IMAGE" --maxmemory-policy allkeys-lru   # display
printf 'FROM %s\nRUN /usr/share/opensearch/bin/opensearch-plugin install --batch analysis-nori\n' "$OPENSEARCH_IMAGE" | docker build -t commerce/opensearch-nori -
docker run -d --name demo-opensearch -p 9200:9200 -e discovery.type=single-node -e DISABLE_SECURITY_PLUGIN=true \
  -e DISABLE_INSTALL_DEMO_CONFIG=true -e OPENSEARCH_JAVA_OPTS='-Xms512m -Xmx512m' commerce/opensearch-nori
until docker exec demo-mysql mysql -uroot -proot -e 'SELECT 1' >/dev/null 2>&1; do sleep 2; done
docker exec demo-mysql mysql -uroot -proot -e 'CREATE DATABASE order_db; CREATE DATABASE coupon_db; CREATE DATABASE notification_db; CREATE DATABASE user_db; CREATE DATABASE display_db'

# 2. 서비스를 local 프로필로
./gradlew bootJar
for service in user order coupon notification catalog display gateway; do
  java -jar "services/$service/app/build/libs/$service-service.jar" --spring.profiles.active=local > "/tmp/demo-$service.log" 2>&1 &
done

# 3. 시험 데이터(gateway가 뜬 뒤. 여러 번 돌려도 같은 결과)
scripts/demo-seed.sh        # 끝에 찍힌 주소를 엽니다. 예: http://localhost:8000/demo/
```

- `scripts/demo-seed.sh`는 사용자 A·B·C(`demo-a/b/c@commerce.local`)를 가입시키고 admin으로 진열 상품 6개, 카테고리별 기본 상품 30개와 옵션 상품 7개, 쿠폰 템플릿 2개(선착순 수량 3·일반), 전시 2개(공개·초안)를 만듭니다. admin 계정 `admin@commerce.local`은 user 서비스의 `local` 프로필이 만들며 비밀번호는 user의 `application-local.yml`의 `USER_LOCAL_ADMIN_PASSWORD`(기본값 `local-admin-1234`)입니다. 기본값과 다르면 `DEMO_ADMIN_PASSWORD`와 `demo.js`의 `ACCOUNTS.admin`을 맞춥니다. 시드 결과의 「반팔 보기」 주소에서 옵션별 가격과 품절을 확인할 수 있습니다. 상품 목록에는 폴로(색상·사이즈), 보틀(용량), 침구 커버(색상·침대 사이즈) 등 선택 방식이 다른 상품도 있습니다.
- 시드는 쿠폰·기획전 번호를 로컬 gateway가 읽는 파일에도 저장합니다. 기본 경로는 `/tmp/commerce-demo-seed.json`이고, 바꿀 때는 시드와 gateway에 같은 `DEMO_SEED_CONFIG`를 지정합니다. 주소에 쿠폰·기획전 번호를 직접 지정하면 그 값을 우선합니다.
- 「다른 사람들 활동」을 켜면 봇 고객 D·E·F가 구매하고 admin 봇이 전시를 바꾸는 요청이 모두 gateway를 지나므로 요청 로그에 「봇」 표시로 남고 로그 필터로 숨길 수 있습니다. 봇은 order 쓰기 제한(주소당 초당 5) 안에서 0.25초 간격 이상으로만 보내고 429가 나면 쉽니다. 팔리는 상품이 5개 미만이면 admin 봇이 예시 상품 6개를 만들고, 재고·전시 상태를 실제로 바꿉니다(깨끗한 상태가 필요하면 DB 컨테이너를 새로 띄웁니다).
- 지우기는 `docker rm -f demo-mysql demo-kafka demo-redis demo-redis-ranking demo-redis-display demo-opensearch`와 서비스 프로세스 종료입니다. 화면은 `services/gateway/app/src/main/resources/demo/`(HTML·CSS·JS 한 벌, 빌드 없음)에 있습니다.

## 서비스·포트·토픽

| 서비스 | 포트(관리 포트) | 저장소 |
|---|---|---|
| order | 8080(9080) | MySQL `order_db`(상품·SKU 원본·주문·결제·outbox) |
| coupon | 8081(9081) | MySQL `coupon_db`, Redis(선착순) |
| notification | 8082(9082) | MySQL `notification_db` |
| user | 8083(9083) | MySQL `user_db` |
| catalog | 8084(9084) | DB 없음. OpenSearch(기본 9200), 랭킹 전용 Redis(기본 6380, `noeviction`) |
| display | 8085(9085) | MySQL `display_db`(전시 지면·구좌·편성), 전시 전용 Redis(기본 6381, `allkeys-lru`) |
| gateway | 8000(9000) | Redis(요청 제한) |

관리 포트는 실행 인수 `--management.server.port`로 켤 때만 열립니다(`local` 프로필은 127.0.0.1에만 바인딩, 운영은 보안 그룹으로 제한).

| 토픽(키) | 발행 → 소비(그룹) |
|---|---|
| `order-events`(`orderId`) | order → notification(`notification`), catalog 랭킹(`catalog-ranking`) |
| `coupon-usage-commands`(`orderId`) | order → coupon(`coupon-usage`) |
| `coupon-usage-results`(`orderId`) | coupon → order(`order-coupon-results`) |
| `coupon-issue-requests`(`templateId`) | coupon → coupon(`coupon-issuer`) |
| `product-events`(`productId`) | order → catalog 색인(`catalog-indexer`) |

실패한 소비는 각 토픽의 `.DLT`로 갑니다(catalog 랭킹은 그룹 전용 `order-events.catalog-ranking.DLT`).

## 폴더

```
services/   서비스 7개. 각각 core·infra·app(gateway는 app만), Gradle 경로 :services:<서비스>:<층>
tests/      system(서비스 통합·API·계약·규칙·e2e, :tests:system)  load(k6 부하 시험 스크립트, Gradle 밖)
scripts/    demo-seed.sh(데모 화면용 시험 데이터를 gateway HTTP로 넣음)
infra/      monitoring(Prometheus·Grafana compose)
config/     detekt 설정·기준선
.claude/    rules(규칙 원본, Claude가 자동으로 읽음)
```

## 모듈

```
services/order/ core(domain+application) · infra(JPA·Querydsl·토스·쿠폰 HTTP·Kafka) · app(presentation+조립, order-service.jar)
services/coupon/ core · infra(JPA·Querydsl·Kafka·Redis) · app(coupon-service.jar)
services/notification/ core · infra(JPA·Querydsl·가짜 업체) · app(Kafka 소비자, notification-service.jar)
services/user/ core · infra(JPA·BCrypt·JWT 서명) · app(가입·로그인·JWKS, user-service.jar, 포트 8083)
services/catalog/ core(search·indexing·ranking) · infra(OpenSearch·Redis·Kafka·order HTTP 클라이언트) · app(검색·인기 API, 색인·랭킹 소비자와 스케줄러, catalog-service.jar, 포트 8084)
services/display/ core(exhibition·viewing) · infra(JPA·Redis·Caffeine·order HTTP 클라이언트) · app(전시 관리 API·고객 조회 API, display-service.jar, 포트 8085)
services/gateway/ app(Spring Cloud Gateway WebFlux: 바깥 API 라우팅·Redis 요청 제한, gateway-service.jar, 포트 8000)
tests/system/  e2e(서비스 jar 프로세스), 경계 규칙(ArchitectureTest·CodeRuleTest), 계약 시험
infra/monitoring/   Prometheus 규칙(SLO·알림)·Grafana 대시보드·compose, 실행과 화면 읽는 법은 infra/monitoring/README.md
tests/load/    k6 측정 스크립트, 폴더별: checkout/(결제 흐름 run.sh·ab.sh) checks/(가벼운 확인 여섯 가지) search/(검색) popular/(인기) display/(전시 display.sh). 파일 지도와 결과는 tests/load/README.md
```

루트 패키지는 `com.commerce`이고 서비스 코드는 `com.commerce.<서비스>.<도메인>.<계층>`(`domain`·`application`·`infra`·`presentation`)입니다.

order·coupon·catalog는 같은 jar를 역할별로 띄울 수 있습니다. 역할은 Spring 프로필로 고릅니다. 프로필을 안 주면 전부 켜지고(로컬 기본), `api`면 HTTP만, `worker`면 스케줄러·Kafka 소비자만 뜹니다(catalog의 worker는 색인·랭킹 소비자와 재색인·재구축·스냅샷 갱신입니다). 다른 프로필과는 쉼표로 겹쳐 줍니다(`--spring.profiles.active=local,worker`).

```bash
java -jar order-service.jar --spring.profiles.active=api
java -jar order-service.jar --spring.profiles.active=worker --server.port=8090
java -jar coupon-service.jar --spring.profiles.active=api
java -jar coupon-service.jar --spring.profiles.active=worker --server.port=8091
java -jar catalog-service.jar --spring.profiles.active=worker --server.port=8092   # OpenSearch와 랭킹 Redis(쿠폰 Redis와 다른 인스턴스)가 있어야 기동
java -jar gateway-service.jar   # 업스트림은 gateway.upstream.<서비스>(환경변수 GATEWAY_UPSTREAM_<서비스>), 서비스마다 주소 하나
```

`local`이 아닌 프로필의 DB 계정은 기본 설정에 없으니 `SPRING_DATASOURCE_USERNAME`·`SPRING_DATASOURCE_PASSWORD`로 줍니다(`local` 프로필은 `<서비스>_DB_USERNAME`·`<서비스>_DB_PASSWORD`, 기본 `root`). 같은 호스트에서 api와 worker를 함께 띄우면 포트가 겹치므로 worker에 `--server.port`를 따로 줍니다. gateway의 업스트림 주소와 order의 `commerce.coupon-base-url`은 api 인스턴스만 가리키고, 인스턴스가 여럿이면 앞단(로드밸런서·Service Connect)이 나눕니다. 외부에는 gateway(8000)만 열고 서비스 포트는 사설 네트워크에 둡니다. 재색인은 ShedLock 임대로 worker 중 하나만 돌고(worker는 몇 대여도 됨) 별칭이 없으면(첫 배포) worker가 기동 뒤 한 번 만듭니다. AWS에 놓는다면 모든 서비스를 api·worker 가리지 않고 2대 이상, 2 AZ에 나눠 올리고 롤링 배포 중에는 worker가 잠깐 겹치므로 상시 배치는 모두 락이나 임대를 둡니다([05 배포](docs/architecture/05-deployment-aws.md)).

- 빌드 설정은 `build-logic/`의 convention plugin(`commerce.kotlin`·`core`·`infra`·`app`·`jpa`·`gateway`·`systemtest`)에 있고, 각 모듈 `build.gradle.kts`가 자기 종류와 쓰는 라이브러리를 직접 적습니다. 의존성 좌표는 `gradle/libs.versions.toml`에 있습니다([빌드 구성](.claude/rules/architecture-build.md#빌드-구성-convention-plugin)).
- core에는 Spring context·tx와 SLF4J가 있습니다. 모듈과 계층 경계는 [아키텍처 규칙](.claude/rules/architecture.md#서비스와-모듈)을 따릅니다.
- 서비스는 서로의 모듈에 의존하지 않고 HTTP·Kafka로만 통신합니다. 서버를 나눌 때 `services/order/*`만 떼어 가면 됩니다.

## 설계 기록

- [트래픽 가정](docs/traffic-assumptions.md): 공개 사례 범위로 둔 단계별 가정과, 노트북에서 잰 측정 상한
- [ADR(결정 기록)](docs/adr/): 릴레이 병목, 결제 결과 불명, 선착순 쿠폰 유실, 핫 키 스탬피드, 집기 쿼리, AWS 배치, 버저닝, 메시지 서명 대신 브로커 인가, Service Connect, worker 여럿의 전체 재색인, 서비스를 boot·app으로 더 쪼개지 않은 이유. 각각 배경 → 선택지 → 고른 이유 → 검증 → 한계

## 어디를 보면 되나

| 파일 | 무엇 |
|---|---|
| `services/order/core/.../checkout/application/CreateCheckoutService.kt`, `SelectCheckoutCouponService.kt`, `CheckoutViewHandler.kt` | 주문서: 장바구니에서 고른 줄을 얼리고(재고·쿠폰은 안 잡음) 쿠폰 서비스의 계산 API로 쿠폰별 할인·결제 금액을 보여 줌 |
| `services/order/core/.../checkout/application/PlaceCheckoutOrderService.kt`, `CheckoutOrderHandler.kt`, `ordering/application/OrderPlacementHandler.kt` | 결제하기: 주문서 id가 멱등키인 주문 생성(재고 차감·이전 PENDING 대체)과 결제 준비 |
| `services/order/core/.../payment/application/PaymentPreparationHandler.kt`, `ConfirmPaymentService.kt` | 결제 사가의 준비(쿠폰 예약·시도)·승인(금액 대조, PENDING → PAYING) |
| `services/order/core/.../payment/application/PaymentResultHandler.kt`, `services/order/core/.../reconciliation/application/ReconcilePaymentsService.kt` | PG 결과 반영과 대사 |
| `services/order/core/.../payment/application/RelayCouponCommandsService.kt`, `outbox/application/RelayOrderEventsService.kt` | 쿠폰 명령의 Kafka 발행(결과 기한·재발행)과 주문 사건의 주문별 Kafka 발행 |
| `services/order/core/.../cancel/application/CancelOrderService.kt`, `PgCancelHandler.kt` | 취소 의도 커밋(고객 요청별 `Idempotency-Key`로 고른 수량 행을 저장해 재요청이 같은 수량을 또 환불하지 않음), 주문 잠금 아래 PG 취소와 결과 반영, 마지막 수량에서 restore |
| `services/order/core/.../ordering/application/ListOrdersService.kt`, `services/order/app/.../ordering/presentation/api/OrderController.kt` | 내 주문 목록: 토큰 소유자의 주문만 `before` 커서로 읽고(`user_id` 조건 고정), 대표 이름·줄 수·취소 카운터는 주문 행에 저장한 값을 읽음 |
| `services/order/core/.../ordering/domain/Order.kt`, `services/order/core/.../payment/domain/service/DiscountAllocator.kt` | 주문 상태 판정과 할인 안분 |
| `services/order/infra/.../payment/infra/tosspayments/TossPaymentsAdapter.kt` | 토스 오류 코드·조회 상태를 승인·최종 실패·결과 불명으로 변환 |
| `services/order/infra/.../outbox/infra/coupon/CouponAdapter.kt` | 쿠폰 `reserve` HTTP 상태를 예약·거절·결과 불명으로 변환 |
| `services/order/core/.../payment/application/ReceiveCouponReplyService.kt`, `services/order/app/.../payment/presentation/consumer/CouponReplyListener.kt` | 쿠폰 결과를 `coupon_commands` 행에 조건부로 반영하고 후속 처리(해제 완료·보상 사건·보류) |
| `services/order/core/.../product/application/ProductChangeHandler.kt`, `AddSkuService.kt`·`ChangeSkuService.kt`·`DeleteSkuService.kt`, `RelayProductEventsService.kt` | 상품·SKU 변경(상품 행 → 모든 SKU 행 PK 순 잠금, 상태 복제·대표가·한도·버전)과 같은 트랜잭션의 `product_events` 기록, `product-events` 발행 |
| `services/order/app/.../product/presentation/api/InternalProductController.kt`, `services/order/app/.../ordering/presentation/api/InternalProductSalesController.kt` | catalog가 부르는 내부 읽기 API(서비스 토큰, 종류별 동시 실행 상한·쿼리 기한) |
| `services/coupon/app/.../usage/presentation/consumer/UsageCommandListener.kt` | 확정·해제·복원 Service → 결과 발행 → ack |
| `services/coupon/core/.../usage/application/ReserveCouponService.kt` 외 `*UsageService.kt` | reserve·confirm·release·restore, 명령 기록, 묘비 |
| `services/coupon/core/.../usage/domain/CouponUsage.kt`, `UsageStatus.kt` | 사용 기록과 상태 값. 확정·해제·복원 판단은 위 `*UsageService.kt`가 직접 합니다 |
| `services/coupon/core/.../firstcome/application/EnterFirstComeService.kt`, `IssueFirstComeService.kt` | 선착순 접수와 최종 발급(한도 조건부 증가, 1인 1장) |
| `services/notification/core/.../application/ReceiveOrderEventService.kt`, `DispatchNotificationsService.kt` | inbox 중복 제거와 임대 기반 발송·재시도 |
| `services/notification/app/.../config/KafkaConsumerConfig.kt` | Kafka 오류 처리기·DLT |
| `services/catalog/core/.../search/application/SearchProductsService.kt` | 색인 후보 → order 재확인(`verified`) → 응답, 가용성 오류에서만 DB 폴백, DB 커서는 검색이 안 될 때만 수락 |
| `services/catalog/core/.../indexing/application/IndexProductEventsService.kt`, `ReindexProductsHandler.kt` | 사건 색인(상품별 최신 버전만)과 전체 재색인(새 인덱스 + 이중 쓰기 → 별칭 교체) |
| `services/catalog/core/.../ranking/application/ApplyOrderEventService.kt`, `services/catalog/infra/src/main/resources/lua/catalog/ranking/apply.lua` | 결제·취소 사건을 시간 버킷에 멱등 반영(Lua) |
| `services/catalog/core/.../ranking/application/RefreshPopularSnapshotService.kt`, `GetPopularProductsService.kt` | 인기 스냅샷의 스케줄러 전용 갱신(ShedLock 임대로 주기당 한 worker, 더 새 스냅샷만 남김)·논리 만료·서빙 상한 |
| `services/catalog/core/.../ranking/application/RebuildRankingService.kt` | order 판매 집계로 새 세대를 채우고 한 번에 교체하는 재구축 |
| `services/display/core/.../exhibition/application/ReplaceExhibitionService.kt`, `PublishExhibitionService.kt`, `WithdrawExhibitionService.kt` | 지면 행 조건부 UPDATE로 직렬화되는 편집 쓰기 계약(expectedVersion, 노출 축소 때 `min_serve_version` 올림, 트랜잭션 밖 공개 검사) |
| `services/display/core/.../viewing/application/GetExhibitionService.kt`, `AssembleExhibitionHandler.kt`, `AssemblyLaneHandler.kt` | 머리 판정(fail-closed)·카드 제공 기한·floor, 인스턴스당 전용 스레드 하나의 단일 비행 조립과 실패 쉼 |
| `services/display/infra/.../viewing/infra/head/LocalCachedExhibitionHeadAdapter.kt`, `.../redis/RedisExhibitionSnapshotStore.kt`, `services/display/infra/src/main/resources/lua/display/save-exhibition.lua` | 지면 머리 로컬 캐시(1.5초 갱신·2.5초 만료), Redis 카드 값과 Lua 게시 |
| `tests/system/...` | e2e(서비스 jar 프로세스), 경계 규칙(ArchitectureTest·CodeRuleTest), 메시지·소스 계약 시험 |
| `infra/monitoring/`, `tests/load/` | SLO·알림·대시보드, k6 측정과 결과 |

주문 서비스의 대사·만료·보류 취소·사건 정리 배치, 쿠폰의 입장(1초)·재발행(30초)·명령 기록 정리, 알림의 정리 배치는 ShedLock(JDBC, `shedlock` 테이블, 배치마다 `@SchedulerLock`)으로 한 인스턴스에서 실행합니다. 못 잡은 인스턴스는 그 실행을 건너뜁니다. 입장 배치가 겹치면 입장 속도가 worker 수만큼 곱해지므로 `lockAtLeastFor`를 주기보다 조금 짧게 둡니다. 릴레이와 알림 발송은 여러 인스턴스가 행·임대로 작업을 나눠 잠금이 없고, 전시 예열은 인스턴스마다 로컬 캐시를 데워야 해 잠금 대상이 아닙니다.

E2E는 `./gradlew e2eTest`로 실행합니다. gateway bootJar는 별도 프로세스로, 주문 서버 2대·쿠폰·알림·사용자·catalog는 스케줄러를 켜고 띄웁니다. gateway를 거쳐 HTTP로만 가입 → 로그인 → 주문 → 결제 → 쿠폰 → 알림과 상품 검색·인기 순위, 429와 `/internal` 차단을 확인합니다. E2E는 `check`에 포함되고 `./gradlew test`에서는 빠집니다.

인터페이스는 타입마다 파일을 둡니다. [코드 작성 규칙](.claude/rules/code-style.md)

사용자 API는 user 서비스가 발급한 `Authorization: Bearer <JWT>`의 `sub`를 사용자 ID로 씁니다. `X-User-Id` 헤더는 읽지 않습니다. 서비스 사이 경로(`/internal/**`)는 서비스 토큰으로 막고 gateway가 라우팅하지 않습니다. PG 웹훅과 상품 조회(`GET /api/v1/products`), catalog의 검색·인기(`GET /api/v1/catalog/search`, `/api/v1/catalog/popular`)는 토큰 없이 받습니다. [인증](.claude/rules/architecture-edge.md#인증)
