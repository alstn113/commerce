#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."
prefix=${1:?성능 비교 기록 이름을 입력하세요}
case $prefix in *[!a-zA-Z0-9._-]*|.|..) exit 2 ;; esac
output="tests/load/out/$prefix"
mkdir -p tests/load/out
mkdir "$output"
architecture=$(docker info --format '{{.Architecture}}')
case $architecture in
  arm64|aarch64) platform=arm64 ;;
  amd64|x86_64) platform=amd64 ;;
  *) echo "지원하지 않는 Docker 아키텍처: $architecture" >&2; exit 2 ;;
esac
CGO_ENABLED=0 GOOS=linux GOARCH=$platform go build -o tests/load/out/three-way-driver tests/load/checks/first-come-three-way.go
docker info --format '{{.NCPU}} {{.MemTotal}} {{.OperatingSystem}}' >"$output/docker.txt"

if [[ ${2:-} == worker-overlap ]]; then
  runs=(1-active 1-paused 2-paused 2-active)
else
  runs=(1-direct 1-single 1-batch 2-single 2-batch 2-direct 3-batch 3-direct 3-single)
fi
build=1
for run in "${runs[@]}"; do
  mode=${run#*-}
  overlap=
  if [[ $mode == active || $mode == paused ]]; then
    overlap=$mode
    mode=batch
  fi
  echo "[$(date -Iseconds)] 시작 $run"
  COMMERCE_COUPON_BUILD=$build COMMERCE_COUPON_WORKER_OVERLAP=$overlap \
    bash tests/load/checks/first-come-three-way-docker.sh "$prefix-$run" "$mode" >"$output/$run.log" 2>&1
  echo "[$(date -Iseconds)] 완료 $run"
  build=0
  sleep 12
done
