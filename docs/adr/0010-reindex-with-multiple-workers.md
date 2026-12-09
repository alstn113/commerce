---
status: accepted
date: 2026-12-01
---

# 0010. 전체 재색인은 worker가 몇 대여도 맞게 새 인덱스에도 같이 쓴다

[← ADR 목록](../adr/) · [배치 설계: 05 AWS 배포 →](../architecture/05-deployment-aws.md)

> **결론:** catalog 전체 재색인(첫 색인 포함)은 ShedLock(랭킹 Redis) 임대 하나로 worker 전체에서 한 번에 하나만 돕니다. 라이브 인덱스를 교체하는 동안 **모든 worker의 색인 소비자가 같은 문서를 새 인덱스에도 같은 외부 버전으로 씁니다**(별칭 `products-reindex-target`). 이 경로는 소비자를 멈추지 않고 상품 스캔과 변경 반영을 병행합니다. 별칭 교체 직전의 경합은 아래 한계에 남아 있습니다.

## 배경과 문제 (Context and Problem Statement)

- 배치 전제는 모든 ECS 서비스가 태스크 2대 이상(2 AZ)이고, 태스크마다 재색인 스케줄러가 함께 돈다는 것입니다([05](../architecture/05-deployment-aws.md)). 태스크가 하나일 때도 롤링 배포(`maximumPercent` 200%)에서는 잠깐 겹칩니다.
- 이전 재색인은 시작한 JVM의 Kafka 리스너만 멈추고(`KafkaListenerEndpointRegistry`), 중복 실행 가드는 프로세스 안 `AtomicBoolean`이었습니다. 다른 worker의 소비자는 계속 돌고, 멈춘 JVM이 그룹을 떠나면 그 파티션도 다른 worker로 넘어갑니다. 그래서 스캔이 이미 지나간 상품의 변경을 다른 worker가 옛 인덱스에만 쓰고, 별칭 교체 뒤 새 인덱스에는 그 변경이 없었습니다.
- 끝의 건수 대조는 같은 상품의 버전 차이를 못 봅니다.

## 결정 기준 (Decision Drivers)

- worker 수와 상관없이 별칭 교체 뒤에 스캔 중 변경이 빠지지 않을 것
- 이미 있는 장치(외부 버전 색인, 랭킹 Redis의 ShedLock, 만드는 중 인덱스의 메타)를 쓰고 새 코디네이터를 만들지 않을 것
- 재색인 때문에 소비가 멈추지 않을 것

## 고려한 선택지 (Considered Options)

- **A. 모든 worker의 소비를 멈춘다.** Redis 같은 곳에 정지 신호를 두고 worker마다 리스너를 멈추는 방식. 좋음: 쓰기 경로가 안 바뀜. 나쁨: 신호를 모든 worker가 알아챌 때까지 기다려야 하고, 재개 신호를 잃으면 소비가 영영 멈추며, 재색인 시간만큼 색인이 늦어짐.
- **B. 이중 쓰기.** 새 인덱스에 별칭 `products-reindex-target`을 붙이고, 소비자가 이 별칭이 있으면(1초 캐시) 같은 문서를 같은 `version`으로 새 인덱스에도 씀. 스캔은 DB 값을 같은 `version`으로 씀. 좋음: 소비가 안 멈추고 순서가 어긋나도 외부 버전이 가림. 나쁨: 쓰기 경로에 분기와 캐시가 생기고 재색인 시작이 전파 대기(캐시 TTL의 2배)만큼 늦어짐.
- **C. 별칭 교체 뒤 Kafka 오프셋을 되감아 다시 소비한다.** 좋음: 쓰기 경로가 안 바뀜. 나쁨: 토픽 보존 기간에 기대고 되감을 위치를 정해야 하며 이 저장소는 오프셋 재생 장치가 없음.
- **D. 교체 전에 DB와 새 인덱스의 버전을 전수 비교한다.** 좋음: 어긋남을 직접 확인. 나쁨: 비교 중에도 변경이 오고, 전량 읽기가 한 번 더 듦.

## 결정 (Decision Outcome)

고른 선택지: "B". 이유: 소비를 멈추지 않으며 정확성이 외부 버전과 시간 순서 하나로 설명됩니다. 새 코디네이터 없이 OpenSearch(별칭)와 이미 쓰는 ShedLock만 씁니다.

- **한 번에 하나**: `ReindexProductsScheduler`(정기)·`BootstrapReindexScheduler`(별칭이 없을 때)가 같은 이름 `catalog-job:reindex`의 `@SchedulerLock`을 쓰고 `lockAtMostFor`는 `stale-building-after`(1시간)와 같습니다. 임대를 쥔 worker가 죽으면 1시간 뒤 임대와 만드는 중 인덱스가 같이 낡은 것으로 풀립니다. 인덱스 이름(`products-v<N>`) 생성이 원자적이라 임대가 없어도 둘째는 `ReindexAlreadyRunningException`으로 거절됩니다(2차 방어).
- **새 인덱스 공개**: 새 인덱스는 만들 때 별칭 `products-reindex-target`을 가지고, 별칭 교체와 같은 `_aliases` 요청에서 이 별칭을 뗍니다. 소비자(`OpenSearchProductIndexAdapter.index`)는 이 별칭이 있는지 1초 캐시로 보고 있으면 `require_alias`로 같은 배치를 한 번 더 씁니다. 별칭이 이미 없어졌으면 404를 무시합니다(자동 인덱스 생성 방지).
- **전파 대기**: 라이브 인덱스를 교체하는 재색인은 새 인덱스를 만든 뒤 캐시 TTL의 2배(기본 2초)를 기다린 다음 스캔합니다. 소비자가 별칭을 못 본 채 쓴 변경은 모두 그 대기 안에 DB에 커밋됐으므로 스캔이 읽습니다. 스캔 뒤에 커밋된 변경은 소비자가 별칭을 보고 새 인덱스에도 씁니다. 첫 색인은 소비자가 라이브 쓰기 별칭을 기다리므로 이 전파 대기를 건너뜁니다. 상품을 채우고 별칭을 연결한 뒤 Kafka 변경을 이어서 반영합니다.
- **건수 대조는 하한**: 스캔 중 온 사건이 스캔에 없던 상품(예: 스캔이 지난 뒤 생긴 상품)을 새 인덱스에 더 넣을 수 있어, 새 인덱스 문서 수가 스캔한 수보다 적을 때만 실패합니다.
- **소비 정지는 없앴습니다**(`ProductEventConsumerControl`·`catalog.indexing.consumer-stop-timeout` 삭제). 이중 쓰기가 있으면 멈출 이유가 없고, 멈춰도 다른 worker가 이어받아 막지도 못했습니다.

### 결과 (Consequences)

- 좋은 점: 다른 worker가 받은 변경도 재색인 중 새 인덱스에 보낼 수 있으며, 소비를 계속합니다.
- 나쁜 점: 재색인 중 색인 쓰기가 두 배가 되고(OpenSearch 쓰기 부하), 쓰기 경로에 별칭 확인 캐시 한 개가 생깁니다. 새 인덱스에 쓰기가 실패하면(429 재시도 소진·장애) 그 배치는 소비 재시도로 다시 처리됩니다.

### 확인 방법 (Confirmation)

- `ReindexClusterIT`: 앱 둘(한 쪽은 소비만, 한 쪽은 재색인만)을 띄워 스캔을 둘째 쪽 요청에서 멈춘 채 이미 스캔한 상품·아직 안 한 상품·새 상품의 사건을 보내고, 별칭 교체 뒤 새 인덱스에 모든 상품의 최신 `version`이 있는지 봅니다. 이중 쓰기를 끄면 실패합니다(확인함). 같은 파일이 worker 둘이 동시에 재색인을 시도해도 한 쪽만 스캔하고 임대가 끝나면 풀리는 것을 봅니다.
- `ReindexProductsServiceIT`(소비가 안 멈춤, 재색인 뒤 `products-reindex-target`이 남지 않음), `ReindexProductsHandlerTest`(전파 대기 뒤 스캔, 건수 하한).

## 선택지별 장단점 (Pros and Cons of the Options)

위 「고려한 선택지」에 적었습니다.

## 한계와 더 볼 것 (More Information)

- 첫 색인은 언제까지의 상품 변경을 반영했는지 대조하기 전에 검색 별칭을 연결합니다. Kafka의 미처리 메시지뿐 아니라 주문 DB의 아웃박스에 아직 발행되지 않은 변경도 남을 수 있습니다.
- 운영 중인 인덱스의 별칭 교체는 진행 중인 이중 쓰기가 끝나기를 기다리지 않습니다. 소비자가 기존 인덱스에 먼저 쓴 뒤 작업용 별칭이 제거되어 두 번째 쓰기의 개별 항목이 404를 받으면, 어댑터는 그 항목을 다시 보내지 않습니다. 복사를 마친 상품이라면 새 인덱스에 이전 버전이 남을 수 있습니다. 위 통합 시험은 새 인덱스에 변경을 반영한 뒤 별칭을 교체하므로 이 경합을 재현하지 않습니다.

- 전파 대기는 모든 worker의 `reindex-target-cache-ttl`이 같다는 가정입니다. 롤링 배포 중 TTL을 바꾸면 큰 쪽의 2배보다 작은 대기로는 안전하지 않습니다.
- 재색인이 `stale-building-after`(1시간)보다 오래 걸리면 임대와 만드는 중 인덱스가 같이 낡은 것으로 취급돼 다른 worker가 새 재색인을 시작할 수 있습니다. 상품이 수백만을 넘으면 이 값을 늘립니다.
- 정기 재색인(`scheduled-reindex-enabled`, 기본 꺼짐)은 worker마다 타이머가 있어 임대가 겹침만 막고 주기당 한 번을 보장하지는 않습니다. 켜려면 한 worker 설정에서만 켭니다.
[재색인과 인덱스 교체 순서](../../services/catalog/core/src/main/kotlin/com/commerce/catalog/indexing/application/ReindexProductsHandler.kt)
