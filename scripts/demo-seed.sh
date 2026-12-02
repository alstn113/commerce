#!/usr/bin/env bash
# 데모 화면(gateway의 /demo/)이 쓰는 시험 데이터를 gateway HTTP로만 넣습니다(DB를 직접 건드리지 않아 색인·캐시·이벤트가 실제 흐름대로 채워집니다).
# 여러 번 돌려도 같은 결과입니다. 상품·전시는 이름으로 찾아 있으면 건너뛰고, 쿠폰 템플릿은 목록 API가 없어 만든 id를 상태 파일에 적어 둡니다.
# 상태 파일은 데모 상품이 아직 없으면 낡은 것으로 보고 무시하므로, 지울 때는 DB 볼륨을 초기화하면 됩니다.
# 사용: scripts/demo-seed.sh   환경 변수: GATEWAY(기본 http://localhost:8000), DEMO_ADMIN_PASSWORD, DEMO_SEED_STATE
set -euo pipefail

GATEWAY=${GATEWAY:-http://localhost:8000}
PASSWORD=demo-pass-1234 # 로컬 예시 값입니다. 화면(demo.js)의 값과 같습니다
ADMIN_EMAIL=admin@commerce.local
ADMIN_PASSWORD=${DEMO_ADMIN_PASSWORD:-local-admin-1234} # user 서비스 local 설정의 admin 비밀번호와 같아야 합니다
STATE=${DEMO_SEED_STATE:-${TMPDIR:-/tmp}/commerce-demo-seed.env}
NAME_NORMAL='데모 일반 상품'
NAME_LAST_ONE='데모 재고 1개'
NAME_SOLD_OUT='데모 품절'
TITLE_PUBLISHED='데모 공개 기획전'
TITLE_DRAFT='데모 초안 기획전'
PERIOD='"startAt":"2026-01-01T00:00:00Z","endAt":"2099-01-01T00:00:00Z"'
TOKEN=''

die() { echo "$*" >&2; exit 1; }

call() { # 인자: 메서드 경로 [본문]. 결과는 CODE(상태 코드)·BODY(본문). TOKEN이 있으면 Bearer로 보냄
  local response
  local args=(-s -w $'\n%{http_code}' -X "$1" "$GATEWAY$2" -H 'Content-Type: application/json')
  if [ -n "$TOKEN" ]; then args+=(-H "Authorization: Bearer $TOKEN"); fi
  if [ -n "${3:-}" ]; then args+=(-d "$3"); fi
  response=$(curl "${args[@]}") || die "gateway에 닿지 못했습니다: $GATEWAY"
  CODE=${response##*$'\n'}
  BODY=${response%$'\n'*}
}

check() { # 인자: 설명 기대코드... 하나도 안 맞으면 멈춤
  local what=$1 expected
  shift
  for expected in "$@"; do
    if [ "$CODE" = "$expected" ]; then return 0; fi
  done
  die "$what 실패(HTTP $CODE): $BODY"
}

field() { printf '%s' "$BODY" | python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; } # 인자: 파이썬 식(d = 응답 본문)

find_by_name() { # 인자: 목록경로 id키 이름키 이름. 커서(nextBefore)를 끝까지 따라가며 id를 찍음(없으면 빈 줄)
  local path=$1 id_key=$2 name_key=$3 wanted=$4 query='' found before
  while :; do
    call GET "$path$query"
    check "목록 $path" 200
    found=$(printf '%s' "$BODY" | python3 -c 'import json,sys; d=json.load(sys.stdin); print(next((i[sys.argv[1]] for i in d["items"] if i[sys.argv[2]]==sys.argv[3]), ""))' "$id_key" "$name_key" "$wanted")
    before=$(field 'd["nextBefore"] or ""')
    if [ -n "$found" ] || [ -z "$before" ]; then echo "$found"; return 0; fi
    query="&before=$before"
  done
}

register_user() { # 인자: 이메일 이름
  call POST /api/v1/users "{\"email\":\"$1\",\"password\":\"$PASSWORD\",\"name\":\"$2\"}"
  check "가입 $1" 201 409 # 409는 이미 있음
}

ensure_product() { # 인자: 이름 가격 재고. 상품 id를 찍음
  local id
  id=$(find_by_name '/api/v1/products?size=50' productId name "$1")
  if [ -z "$id" ]; then
    call POST /api/v1/products "{\"name\":\"$1\",\"price\":$2,\"stock\":$3}"
    check "상품 $1" 200
    id=$(field 'd["productId"]')
  fi
  echo "$id"
}

create_template() { # 인자: 이름 할인액 수량 선착순(true·false). 선착순이면 대기열도 켬
  call POST /api/v1/coupon-templates \
    "{\"name\":\"$1\",\"discountType\":\"FIXED\",\"discountValue\":$2,\"minOrderAmount\":0,\"maxIssueCount\":$3,\"validDays\":30,\"firstCome\":$4,\"waitingRoom\":$4}"
  check "쿠폰 템플릿 $1" 200
  field 'd["templateId"]'
}

ensure_exhibition() { # 인자: 제목 공개여부(true·false). 전시 id를 찍음
  local id version section
  id=$(find_by_name '/api/v1/display/admin/exhibitions?size=50' exhibitionId title "$1")
  if [ -n "$id" ]; then echo "$id"; return 0; fi
  section="{\"title\":\"데모 상품\",\"type\":\"PRODUCT_LIST\",\"selectionType\":\"MANUAL\",\"sortOrder\":0,\"status\":\"PUBLISHED\",$PERIOD,\"productIds\":[$PRODUCT_IDS]}"
  call POST /api/v1/display/admin/exhibitions "{\"title\":\"$1\",$PERIOD}"
  check "전시 $1" 201
  id=$(field 'd["exhibitionId"]')
  version=$(field 'd["version"]')
  call PUT "/api/v1/display/admin/exhibitions/$id" "{\"title\":\"$1\",$PERIOD,\"expectedVersion\":$version,\"sections\":[$section]}"
  check "전시 $1 편성" 200
  version=$(field 'd["version"]')
  if [ "$2" = true ]; then
    call POST "/api/v1/display/admin/exhibitions/$id/publish" "{\"expectedVersion\":$version}"
    check "전시 $1 공개" 200
  fi
  echo "$id"
}

echo "gateway $GATEWAY 기다리는 중…"
for _ in $(seq 1 60); do
  if curl -sf -o /dev/null "$GATEWAY/.well-known/jwks.json"; then break; fi
  sleep 1
done
curl -sf -o /dev/null "$GATEWAY/.well-known/jwks.json" || die "gateway나 user 서비스가 떠 있지 않습니다: $GATEWAY"

register_user demo-a@commerce.local A
register_user demo-b@commerce.local B
register_user demo-c@commerce.local C
call POST /api/v1/auth/tokens "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASSWORD\"}"
check "admin 로그인(user 서비스 local 설정의 admin 계정과 DEMO_ADMIN_PASSWORD를 확인합니다)" 200
TOKEN=$(field 'd["accessToken"]')

seeded=$(find_by_name '/api/v1/products?size=50' productId name "$NAME_NORMAL")
FIRST_ID=''
NORMAL_ID=''
if [ -n "$seeded" ] && [ -f "$STATE" ]; then
  FIRST_ID=$(sed -n 's/^FIRST_COME_TEMPLATE_ID=//p' "$STATE")
  NORMAL_ID=$(sed -n 's/^NORMAL_TEMPLATE_ID=//p' "$STATE")
fi
if [ -z "$FIRST_ID" ] || [ -z "$NORMAL_ID" ]; then
  FIRST_ID=$(create_template '오픈 기념 선착순 쿠폰' 1000 3 true)
  NORMAL_ID=$(create_template '첫 구매 할인 쿠폰' 3000 100000 false)
  printf 'FIRST_COME_TEMPLATE_ID=%s\nNORMAL_TEMPLATE_ID=%s\n' "$FIRST_ID" "$NORMAL_ID" > "$STATE"
fi

PRODUCT_NORMAL=$(ensure_product "$NAME_NORMAL" 19000 100)
PRODUCT_LAST_ONE=$(ensure_product "$NAME_LAST_ONE" 9000 1)
PRODUCT_SOLD_OUT=$(ensure_product "$NAME_SOLD_OUT" 5000 0)
PRODUCT_IDS="$PRODUCT_NORMAL,$PRODUCT_LAST_ONE,$PRODUCT_SOLD_OUT"
EXHIBITION_PUBLISHED=$(ensure_exhibition "$TITLE_PUBLISHED" true)
EXHIBITION_DRAFT=$(ensure_exhibition "$TITLE_DRAFT" false)

cat <<SUMMARY
시드 완료(여러 번 돌려도 같은 결과입니다)
  사용자   demo-a/b/c@commerce.local (비밀번호 $PASSWORD), $ADMIN_EMAIL
  상품     $NAME_NORMAL=$PRODUCT_NORMAL, $NAME_LAST_ONE=$PRODUCT_LAST_ONE, $NAME_SOLD_OUT=$PRODUCT_SOLD_OUT
  쿠폰     선착순(수량 3, 대기열 있음)=$FIRST_ID, 일반=$NORMAL_ID
  전시     $TITLE_PUBLISHED=$EXHIBITION_PUBLISHED, $TITLE_DRAFT=$EXHIBITION_DRAFT
열기: $GATEWAY/demo/?first=$FIRST_ID&normal=$NORMAL_ID&exhibition=$EXHIBITION_PUBLISHED
SUMMARY
