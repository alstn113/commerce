# 로컬 데모 실행과 테스트

[프로젝트 개요](../README.md) · [서비스별 포트](architecture/02-containers.md#서비스별-포트)

이전 쿠폰 V1을 이미 적용한 로컬 DB는 새 V1의 Flyway 검증을 통과하지 못합니다. 필요한 데이터를 보관한 뒤 새 데모 DB를 준비하세요.

## 준비

JDK 25, Python 3과 Docker를 준비하고 저장소 루트에서 아래 명령을 실행합니다. 결제와 알림톡은 이 PC에 띄운 모의 HTTP 서버로 보냅니다. OpenSearch의 한국어 형태소 분석 플러그인(nori)을 설치하는 첫 빌드에는 인터넷 연결이 필요합니다. 컨테이너 버전은 [이미지 목록](../tests/images.properties)에서 읽습니다.

### 1. 인프라 시작

처음 실행할 때 MySQL, Kafka, Valkey 세 인스턴스, OpenSearch를 띄웁니다. Valkey는 쿠폰·요청 제한·알림 발송 한도, 인기 순위, 기획전 캐시 용도로 분리합니다. 아래 명령은 새 데이터베이스를 만듭니다. 기존 데모 컨테이너를 중지했다면 `docker start`로 다시 시작하세요. Flyway 체크섬이 다른 예전 DB는 보존하고 현재 스키마에는 빈 DB를 사용하세요.

```bash
. tests/images.properties
docker run -d --name demo-mysql -e MYSQL_ROOT_PASSWORD=root -p 3306:3306 "$MYSQL_IMAGE"
docker run -d --name demo-kafka -p 9092:9092 "$KAFKA_IMAGE"
docker run -d --name demo-redis -p 6379:6379 "$VALKEY_IMAGE"                                           # 쿠폰·gateway 요청 제한·알림 발송 한도
docker run -d --name demo-redis-ranking -p 6380:6379 "$VALKEY_IMAGE" --maxmemory-policy noeviction    # catalog 랭킹
docker run -d --name demo-redis-display -p 6381:6379 "$VALKEY_IMAGE" --maxmemory-policy allkeys-lru   # display
printf 'FROM %s\nRUN /usr/share/opensearch/bin/opensearch-plugin install --batch analysis-nori\n' "$OPENSEARCH_IMAGE" | docker build -t commerce/opensearch-nori -
docker run -d --name demo-opensearch -p 9200:9200 -e discovery.type=single-node -e DISABLE_SECURITY_PLUGIN=true \
  -e DISABLE_INSTALL_DEMO_CONFIG=true -e OPENSEARCH_JAVA_OPTS='-Xms512m -Xmx512m' commerce/opensearch-nori
until docker exec demo-mysql mysql -uroot -proot -e 'SELECT 1' >/dev/null 2>&1; do sleep 2; done
until docker exec demo-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list >/dev/null 2>&1; do sleep 2; done
for topic in order-events product-events; do
  docker exec demo-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --create --if-not-exists --topic "$topic" --partitions 3 --replication-factor 1
done
docker exec demo-mysql mysql -uroot -proot -e 'CREATE DATABASE order_db; CREATE DATABASE coupon_db; CREATE DATABASE notification_db; CREATE DATABASE user_db; CREATE DATABASE display_db'
```

### 2. 서비스 시작

```bash
python3 scripts/fake-toss.py --port 19091 &
python3 scripts/fake-alimtalk.py --port 18085 --tps 200 &
./gradlew bootJar
for service in user order coupon notification catalog display gateway; do
  java -jar "services/$service/boot/build/libs/$service-service.jar" --spring.profiles.active=local > "/tmp/demo-$service.log" 2>&1 &
done
```

서비스별 로그는 `/tmp/demo-서비스명.log`에 있습니다. 서비스마다 API와 백그라운드 작업(스케줄러·Kafka 소비자)이 같은 프로세스에서 실행됩니다. 포트는 [서비스 구성](architecture/02-containers.md)에서 확인하세요.

### 3. 상품과 쿠폰 준비

```bash
scripts/demo-seed.sh
```

시드가 끝나면 [로컬 쇼핑몰](http://localhost:8000/demo/)을 엽니다. 시드는 다시 실행해도 같은 데이터를 사용합니다. 옵션 상품, 일반·선착순 쿠폰, 기획전과 테스트 계정을 준비하고, 쿠폰·기획전 번호를 로컬 gateway가 읽는 `/tmp/commerce-demo-seed.json`에 기록합니다. 경로를 바꾸면 시드와 gateway에 같은 `DEMO_SEED_CONFIG` 값을 지정하세요.

로컬 관리자 계정은 `admin@commerce.local`이고 기본 비밀번호는 `local-admin-1234`입니다. 비밀번호를 변경했다면 user 서비스의 `USER_LOCAL_ADMIN_PASSWORD`, 시드의 `DEMO_ADMIN_PASSWORD`, 데모의 `ACCOUNTS.admin` 값을 맞추세요. DB 계정과 서비스 토큰도 로컬 실습용입니다.

## 데모에서 확인할 것

- **구매와 취소.** 상단의 ‘둘러보기’를 누르면 다음 동작이 강조됩니다. 색상과 사이즈를 골라 장바구니에 담고, 주문서에서 쿠폰을 적용한 뒤 테스트 카드로 결제하세요. 주문 내역에서 취소하고 개발 도구의 재고 탭에서 선택한 SKU 수량이 돌아오는지 확인할 수 있습니다.
- **거래 알림.** 결제하거나 취소한 계정으로 ‘알림’을 열면 인앱 기록과 알림톡 접수 상태가 보입니다. 모의 수신자 ID와 본문은 `curl -fsS http://127.0.0.1:18085/deliveries`로 확인합니다. 이 목록은 모의 서버가 종료되면 사라집니다. [외부 알림 계약](notification-provider.md) · [결제 계약과 대사](payment-provider.md)
- **쿠폰 발급.** 홈의 ‘쿠폰 모음’에서 쿠폰을 받고 내 계정의 쿠폰함에서 확인합니다. 선착순 쿠폰의 접수·발급 요청은 개발 도구에서 볼 수 있습니다.
- **운영.** 상단의 ‘관리자’에서 상품과 판매 상태를 변경합니다. 개발 도구에서는 별도 운영자 계정으로 재고를 조정하거나 선착순 행사를 다시 열 수 있습니다. ‘다른 사람들 활동’을 켜면 테스트 고객의 구매 요청도 함께 표시됩니다.

## 종료와 재시작

2단계를 실행한 터미널에서 `jobs -l`로 모의 서버 두 개와 데모 JVM을 확인하고 해당 PID를 `kill`로 종료합니다. 다음 명령은 컨테이너를 중지하고 데이터를 보존합니다. 다시 사용할 때는 같은 이름으로 `docker start`한 뒤 서비스를 시작하세요.

```bash
docker stop demo-mysql demo-kafka demo-redis demo-redis-ranking demo-redis-display demo-opensearch
```

## 테스트

```bash
./gradlew spotlessCheck detekt test integrationTest e2eTest
```

통합 테스트는 Testcontainers가 자체 인프라를 띄우므로 데모를 미리 실행할 필요가 없습니다. `test`는 서비스별 테스트와 계약·구조 검사를, `e2eTest`는 실제 서비스 프로세스를 gateway로 연결해 구매와 취소 등 전체 흐름을 검증합니다. 부하 시험 조건과 측정값은 [부하 시험 안내](../tests/load/README.md)에 있습니다.
