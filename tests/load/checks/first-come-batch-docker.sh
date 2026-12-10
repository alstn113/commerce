#!/usr/bin/env bash
set -euo pipefail

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)
image=eclipse-temurin:25-jdk@sha256:83f4a7fc27df94dcc7b8de04d14cbbba8da14406f921e966969c3b09000aa507
run_name=${1:?실험 이름을 입력하세요}
if [[ "$run_name" == *[!a-zA-Z0-9._-]* || "$run_name" == "." || "$run_name" == ".." ]]; then
  echo "실험 이름에는 영문, 숫자, 점, 밑줄, 붙임표만 쓸 수 있습니다." >&2
  exit 1
fi
output="$repo/tests/load/out/$run_name"
if [[ -e "$output" ]]; then
  echo "실험 결과 경로가 이미 존재합니다: $output" >&2
  exit 1
fi
common=(
  --rm --cpus 4
  --mount "type=bind,source=$repo,target=/workspace"
  --mount type=volume,source=commerce-coupon-bench-gradle,target=/root/.gradle
  -w /workspace
)

docker run "${common[@]}" --memory 5g --memory-swap 5g "$image" \
  ./gradlew --no-daemon --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=896m -Dfile.encoding=UTF-8' \
  -Pkotlin.compiler.execution.strategy=in-process \
  :services:coupon:boot:integrationTestClasses --console=plain

docker run "${common[@]}" --name commerce-coupon-bench-fixed --memory 3g --memory-swap 3g \
  --mount type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e "COMMERCE_COUPON_LOAD=/workspace/tests/load/out/$run_name" \
  -e COMMERCE_COUPON_LOAD_FIXED=1 \
  -e "COMMERCE_COUPON_EXTERNAL_HOST_ROOT=$repo" \
  -e "COMMERCE_COUPON_EXTERNAL_EVENTS=${COMMERCE_COUPON_EXTERNAL_EVENTS:-1}" \
  -e "COMMERCE_COUPON_MYSQL_CPU_QUOTA=${COMMERCE_COUPON_MYSQL_CPU_QUOTA:-150000}" \
  -e "COUPON_FIRST_COME_BATCH_ENABLED=${COUPON_FIRST_COME_BATCH_ENABLED:-false}" \
  -e "COUPON_FIRST_COME_BATCH_SIZE=${COUPON_FIRST_COME_BATCH_SIZE:-50}" \
  -e "COMMERCE_COUPON_LOAD_SECONDS=${COMMERCE_COUPON_LOAD_SECONDS:-8}" \
  -e "COMMERCE_COUPON_LOAD_RATES=${COMMERCE_COUPON_LOAD_RATES:-900}" \
  "$image" ./gradlew --no-daemon --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx768m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' \
  -Pkotlin.compiler.execution.strategy=in-process \
  :services:coupon:boot:integrationTest --tests "*FirstComeExternalLoadIT" --rerun --console=plain
