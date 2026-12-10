#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."
prefix=${1:?성능 비교 기록 이름을 입력하세요}
case $prefix in *[!a-zA-Z0-9._-]*|.|..) exit 2 ;; esac
output="tests/load/out/$prefix"
mkdir -p tests/load/out
mkdir "$output"
sysctl hw.ncpu hw.memsize >"$output/host.txt"
docker info --format '{{.NCPU}} {{.MemTotal}} {{.OperatingSystem}}' >"$output/docker.txt"

failed=0
for workload in 8-a1 8-b1 8-b2 8-a2 8-a3 8-b3 24-b1 24-a1 24-a2 24-b2 24-b3 24-a3; do
  seconds=${workload%%-*}
  batch=false
  if [[ $workload == *-b* ]]; then
    batch=true
  fi

  COMMERCE_COUPON_LOAD_SECONDS="$seconds" COMMERCE_COUPON_LOAD_RATES=900 \
    COMMERCE_COUPON_EXTERNAL_EVENTS=1 COMMERCE_COUPON_MYSQL_CPU_QUOTA=150000 \
    COUPON_FIRST_COME_BATCH_ENABLED="$batch" COUPON_FIRST_COME_BATCH_SIZE=50 \
    bash tests/load/checks/first-come-batch-docker.sh "$prefix-$workload" >"$output/$workload.log" 2>&1 &
  process=$!
  while kill -0 "$process" 2>/dev/null; do
    {
      date -Iseconds
      docker ps --format '{{.Names}} {{.Image}}'
      docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}} {{.BlockIO}}'
    } >>"$output/$workload.stats" 2>&1
    sleep 3
  done
  rc=0
  wait "$process" || rc=$?
  printf '%s\n' "$rc" >"$output/$workload.exit"
  if (( rc != 0 )); then
    failed=1
  fi
  sleep 12
done
exit "$failed"
