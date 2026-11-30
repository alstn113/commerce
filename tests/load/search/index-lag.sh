#!/usr/bin/env bash
# 대량 갱신 색인 지연 측정: 서명한 product-events(PRODUCT_UPDATED, version VERSION, 같은 상품에 다시 쏠 때는 더 큰 값)를 Kafka에 초당 RATE건씩 SECONDS초 동안 쏘고,
# 끝난 뒤 인덱스 문서의 indexedAt - occurredAt(밀리초) 분포를 OpenSearch 집계로 읽는다. occurredAt은 보내는 순간의 시각입니다.
# 사용: tests/load/search/index-lag.sh KAFKA_CONTAINER MYSQL_CONTAINER OPENSEARCH_URL [RATE=500] [SECONDS=30] [SECRET=local-internal-service-token] [VERSION=2]
# 전제: seed-products.sql로 시드를 넣고 catalog 전체 재색인을 끝냈으며(문서 version 1), catalog가 role all(또는 worker)로 떠 있어야 합니다.
#       이름은 ASCII로 보냅니다(콘솔 프로듀서의 표준입력 인코딩 때문). 이 측정은 문서 이름·가격을 바꾸므로 검색 측정 뒤에 하세요.
set -euo pipefail
KAFKA=$1; MYSQL=$2; OPENSEARCH=$3; RATE=${4:-500}; SECONDS_TO_RUN=${5:-30}; SECRET=${6:-local-internal-service-token}; VERSION=${7:-2}
COUNT=$((RATE * SECONDS_TO_RUN))
IDS=$(mktemp)
docker exec "$MYSQL" mysql -uroot -proot -N -B order_db \
  -e "SELECT id FROM products WHERE status = 'ON_SALE' ORDER BY RAND() LIMIT $COUNT" 2>/dev/null > "$IDS"
START_MS=$(($(date +%s) * 1000))
python3 - "$SECRET" "$IDS" "$RATE" "$VERSION" <<'PYTHON' | docker exec -i "$KAFKA" /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic product-events \
  --property parse.key=true --property parse.headers=true --producer-property linger.ms=5 > /dev/null
import datetime, hashlib, hmac, json, random, sys, time, uuid
secret, ids_path, rate, version = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
topic = 'product-events'
started = time.monotonic()
for index, line in enumerate(open(ids_path)):
    product_id = int(line)
    wait = started + index / rate - time.monotonic()
    if wait > 0:
        time.sleep(wait)
    occurred_at = datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%S.%f')[:-3] + 'Z'
    value = json.dumps({'type': 'PRODUCT_UPDATED', 'eventId': str(uuid.uuid4()), 'productId': product_id, 'version': version,
                        'occurredAt': occurred_at,
                        'data': {'name': 'perf item %d' % product_id, 'category': 'cat-001',
                                 'price': 1000 * random.randint(1, 5000), 'status': 'ON_SALE'}},
                       separators=(',', ':'))
    signature = hmac.new(secret.encode(), ('%s\n%d\n%s' % (topic, product_id, value)).encode(), hashlib.sha256).hexdigest()
    sys.stdout.write('x-internal-signature:%s\t%d\t%s\n' % (signature, product_id, value))
    if index % 10 == 9:
        sys.stdout.flush()
PYTHON
rm -f "$IDS"
echo "sent $COUNT events at $RATE/s since $START_MS; waiting for the indexer to drain"
indexed() {
  curl -s "$OPENSEARCH/products/_count" -H 'Content-Type: application/json' \
    -d "{\"query\":{\"range\":{\"occurredAt\":{\"gte\":$START_MS}}}}" | sed -E 's/.*"count":([0-9]+).*/\1/'
}
for _ in $(seq 1 120); do
  [ "$(indexed)" = "$COUNT" ] && break
  sleep 1
done
echo "indexed documents with occurredAt >= start: $(indexed) of $COUNT"
curl -s "$OPENSEARCH/products/_search?size=0" -H 'Content-Type: application/json' -d "{
  \"query\": {\"range\": {\"occurredAt\": {\"gte\": $START_MS}}},
  \"aggs\": {\"lag_ms\": {\"percentiles\": {\"percents\": [50, 95, 99, 100], \"script\": {
    \"source\": \"doc['indexedAt'].value.toInstant().toEpochMilli() - doc['occurredAt'].value.toInstant().toEpochMilli()\"}}}}}"
echo
