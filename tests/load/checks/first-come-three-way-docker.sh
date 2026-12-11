#!/usr/bin/env bash
set -euo pipefail

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)
image=eclipse-temurin:25-jdk@sha256:83f4a7fc27df94dcc7b8de04d14cbbba8da14406f921e966969c3b09000aa507
run_name=${1:?실험 이름을 입력하세요}
mode=${2:?direct, single, batch 중 하나를 입력하세요}
case $mode in direct|single|batch) ;; *) exit 2 ;; esac
batch=false
if [[ $mode == batch ]]; then
  batch=true
fi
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

if [[ ${COMMERCE_COUPON_BUILD:-1} == 1 ]]; then
  docker run "${common[@]}" --memory 5g --memory-swap 5g "$image" \
    ./gradlew --no-daemon --max-workers=2 \
    '-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=896m -Dfile.encoding=UTF-8' \
    -Pkotlin.compiler.execution.strategy=in-process \
    :services:coupon:boot:integrationTestClasses --console=plain
fi

docker run "${common[@]}" --name commerce-coupon-bench-fixed --memory 3g --memory-swap 3g \
  --mount type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -e "COMMERCE_COUPON_LOAD=/workspace/tests/load/out/$run_name" \
  -e COMMERCE_COUPON_LOAD_FIXED=1 \
  -e "COMMERCE_COUPON_EXTERNAL_HOST_ROOT=$repo" \
  -e "COMMERCE_COUPON_MODE=$mode" \
  -e "COMMERCE_COUPON_WORKER_OVERLAP=${COMMERCE_COUPON_WORKER_OVERLAP:-}" \
  -e "COMMERCE_COUPON_MYSQL_CPU_QUOTA=${COMMERCE_COUPON_MYSQL_CPU_QUOTA:-150000}" \
  -e "COUPON_FIRST_COME_BATCH_ENABLED=$batch" \
  -e COUPON_FIRST_COME_BATCH_SIZE=50 \
  "$image" ./gradlew --no-daemon --max-workers=2 \
  '-Dorg.gradle.jvmargs=-Xmx768m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' \
  -Pkotlin.compiler.execution.strategy=in-process \
  :services:coupon:boot:integrationTest --tests "*FirstComeThreeWayLoadIT" --rerun --console=plain
