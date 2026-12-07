# 부하 시험용 포트는 데모와 분리합니다. 구버전 jar를 돌릴 때는 그 버전의 내장 PG를 씁니다.
provider_running() {
  local name=$1 file=$2 pid
  [ -f "$file" ] || return 1
  read -r pid < "$file" || return 1
  [[ "$pid" =~ ^[0-9]+$ ]] || return 1
  ps -p "$pid" -o command= | grep -Fq "/fake-$name.py --port"
}

providers_up() {
  local src=$1 run_dir=$2 latency=${3:-300ms} delay
  [ -f "$src/scripts/fake-toss.py" ] || return 0
  case "$latency" in
    *ms) delay=${latency%ms} ;;
    *s) delay=$(( ${latency%s} * 1000 )) ;;
    *) echo "PG_LATENCY 단위는 ms 또는 s로 지정해 주세요." >&2; return 1 ;;
  esac
  export COMMERCE_TOSS_BASE_URL=http://127.0.0.1:19191
  export NOTIFICATION_MAIL_BASE_URL=http://127.0.0.1:18185
  export NOTIFICATION_MAIL_USER_BASE_URL=http://127.0.0.1:18083
  export NOTIFICATION_ALIMTALK_BASE_URL=http://127.0.0.1:18185
  local name notification_provider=ses
  if [ -f "$src/scripts/fake-alimtalk.py" ]; then
    notification_provider=alimtalk
  fi
  for name in toss "$notification_provider"; do
    if provider_running "$name" "$run_dir/fake-$name.pid"; then continue; fi
    if [ "$name" = toss ]; then
      python3 "$src/scripts/fake-toss.py" --port 19191 --latency-ms "$delay" > "$run_dir/fake-toss.log" 2>&1 &
    else
      python3 "$src/scripts/fake-$name.py" --port 18185 > "$run_dir/fake-$name.log" 2>&1 &
    fi
    echo $! > "$run_dir/fake-$name.pid"
  done
  local attempt
  for attempt in {1..50}; do
    if head -1 "$run_dir/fake-toss.log" | grep -qx 19191 && head -1 "$run_dir/fake-$notification_provider.log" | grep -qx 18185; then
      return 0
    fi
    if ! kill -0 "$(cat "$run_dir/fake-toss.pid")" 2>/dev/null || ! kill -0 "$(cat "$run_dir/fake-$notification_provider.pid")" 2>/dev/null; then
      break
    fi
    sleep 0.1
  done
  echo "모의 서버를 시작하지 못했습니다. $run_dir/fake-*.log 파일을 확인해 주세요." >&2
  providers_down "$run_dir"
  return 1
}

providers_down() {
  local file name
  for name in toss ses alimtalk; do
    file="$1/fake-$name.pid"
    if provider_running "$name" "$file"; then
      kill "$(cat "$file")" 2>/dev/null || true
    fi
    rm -f "$file"
  done
}
