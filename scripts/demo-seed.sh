#!/usr/bin/env bash
# 데모 화면(gateway의 /demo/)이 쓰는 시험 데이터를 gateway HTTP로만 넣습니다(DB를 직접 건드리지 않아 색인·캐시·이벤트가 실제 흐름대로 채워집니다).
# 여러 번 돌려도 같은 결과입니다. 상품·전시는 이름으로 찾아 있으면 건너뛰고, 쿠폰 템플릿은 목록 API가 없어 만든 id를 상태 파일에 적어 둡니다.
# 상태 파일은 데모 상품이 아직 없으면 낡은 것으로 보고 무시하므로, 지울 때는 DB 볼륨을 초기화하면 됩니다.
# 사용: scripts/demo-seed.sh   환경 변수: GATEWAY(기본 http://localhost:8000), DEMO_ADMIN_PASSWORD, DEMO_SEED_STATE, DEMO_SEED_CONFIG
set -euo pipefail

GATEWAY=${GATEWAY:-http://localhost:8000}
PASSWORD=demo-pass-1234 # 로컬 예시 값입니다. 화면(demo.js)의 값과 같습니다
ADMIN_EMAIL=admin@commerce.local
ADMIN_PASSWORD=${DEMO_ADMIN_PASSWORD:-local-admin-1234} # user 서비스 local 설정의 admin 비밀번호와 같아야 합니다
STATE=${DEMO_SEED_STATE:-${TMPDIR:-/tmp}/commerce-demo-seed.env}
SETUP_FILE=${DEMO_SEED_CONFIG:-/tmp/commerce-demo-seed.json}
NAME_NORMAL='데일리 스테인리스 텀블러'
NAME_LAST_ONE='라이트 캔버스 에코백'
NAME_SOLD_OUT='오트밀 세라믹 머그'
NAME_TSHIRT='베이직 반팔 티셔츠'
TITLE_PUBLISHED='일상에 더하는 기본 아이템'
TITLE_DRAFT='주말을 위한 가벼운 준비'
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

ensure_product() { # 인자: 이름, 생성 요청 JSON, 이전 시드 이름(선택). 상품 id를 찍음
  local id
  id=$(find_by_name '/api/v1/products?size=50' productId name "$1")
  if [ -z "$id" ] && [ -n "${3:-}" ]; then
    id=$(find_by_name '/api/v1/products?size=50' productId name "$3")
    if [ -n "$id" ]; then
      local rename
      rename=$(printf '%s' "$2" | python3 -c 'import json,sys; d=json.load(sys.stdin); print(json.dumps({k:d[k] for k in ("name","category")}))')
      call PATCH "/api/v1/products/$id" "$rename"
      check "상품 $3 이름 변경" 200
    fi
  fi
  if [ -z "$id" ]; then
    call POST /api/v1/products "$2"
    check "상품 $1" 200
    id=$(field 'd["productId"]')
  fi
  echo "$id"
}

create_template() { # 인자: 이름 할인액 수량 선착순(true·false)
  call POST /api/v1/coupon-templates \
    "{\"name\":\"$1\",\"discountType\":\"FIXED\",\"discountValue\":$2,\"minOrderAmount\":0,\"maxIssueCount\":$3,\"validDays\":30,\"firstCome\":$4}"
  check "쿠폰 템플릿 $1" 200
  field 'd["templateId"]'
}

publish_exhibition() {
  local id=$1 version=$2 title=$3 attempt
  for attempt in 1 2 3 4 5; do
    call POST "/api/v1/display/admin/exhibitions/$id/publish" "{\"expectedVersion\":$version}"
    # 첫 상품 조회가 늦으면 전시 서버가 공개 요청을 거절할 수 있습니다.
    if [ "$CODE" != 503 ] || [[ "$BODY" != *EXHIBITION_PRODUCTS_UNAVAILABLE* ]] || [ "$attempt" = 5 ]; then
      check "전시 $title 공개" 200
      return
    fi
    sleep 1
  done
}

ensure_exhibition() { # 인자: 제목, 공개 여부, 이전 시드 제목. 전시 id를 찍음
  local id version section legacy
  id=$(find_by_name '/api/v1/display/admin/exhibitions?size=50' exhibitionId title "$1")
  if [ -n "$id" ]; then
    if [ "$2" = true ]; then
      call GET "/api/v1/display/admin/exhibitions/$id"
      check "전시 $1 조회" 200
      if [ "$(field 'd["status"]')" = DRAFT ]; then
        publish_exhibition "$id" "$(field 'd["version"]')" "$1"
      fi
    fi
    echo "$id"
    return 0
  fi
  legacy=$(find_by_name '/api/v1/display/admin/exhibitions?size=50' exhibitionId title "$3")
  section="{\"title\":\"추천 상품\",\"type\":\"PRODUCT_LIST\",\"selectionType\":\"MANUAL\",\"sortOrder\":0,\"status\":\"PUBLISHED\",$PERIOD,\"productIds\":[$PRODUCT_IDS]}"
  if [ -n "$legacy" ]; then
    id=$legacy
    call GET "/api/v1/display/admin/exhibitions/$id"
    check "이전 전시 $3 조회" 200
  else
    call POST /api/v1/display/admin/exhibitions "{\"title\":\"$1\",$PERIOD}"
    check "전시 $1" 201
    id=$(field 'd["exhibitionId"]')
  fi
  version=$(field 'd["version"]')
  call PUT "/api/v1/display/admin/exhibitions/$id" "{\"title\":\"$1\",$PERIOD,\"expectedVersion\":$version,\"sections\":[$section]}"
  check "전시 $1 편성" 200
  version=$(field 'd["version"]')
  if [ -z "$legacy" ] && [ "$2" = true ]; then
    publish_exhibition "$id" "$version" "$1"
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
if [ -z "$seeded" ]; then seeded=$(find_by_name '/api/v1/products?size=50' productId name '데모 일반 상품'); fi
FIRST_ID=''
NORMAL_ID=''
if [ -n "$seeded" ] && [ -f "$STATE" ]; then
  FIRST_ID=$(sed -n 's/^DIRECT_FIRST_COME_TEMPLATE_ID=//p' "$STATE")
  NORMAL_ID=$(sed -n 's/^NORMAL_TEMPLATE_ID=//p' "$STATE")
fi
if [ -z "$FIRST_ID" ]; then
  FIRST_ID=$(create_template '오픈 기념 선착순 쿠폰' 1000 3 true)
fi
if [ -z "$NORMAL_ID" ]; then
  NORMAL_ID=$(create_template '첫 구매 할인 쿠폰' 3000 100000 false)
fi
printf 'DIRECT_FIRST_COME_TEMPLATE_ID=%s\nNORMAL_TEMPLATE_ID=%s\n' "$FIRST_ID" "$NORMAL_ID" > "$STATE"

PRODUCT_NORMAL=$(ensure_product "$NAME_NORMAL" "{\"name\":\"$NAME_NORMAL\",\"category\":\"주방\",\"price\":19000,\"stock\":100}" '데모 일반 상품')
PRODUCT_LAST_ONE=$(ensure_product "$NAME_LAST_ONE" "{\"name\":\"$NAME_LAST_ONE\",\"category\":\"패션잡화\",\"price\":9000,\"stock\":1}" '데모 재고 1개')
PRODUCT_SOLD_OUT=$(ensure_product "$NAME_SOLD_OUT" "{\"name\":\"$NAME_SOLD_OUT\",\"category\":\"주방\",\"price\":5000,\"stock\":0}" '데모 품절')
PRODUCT_LAMP=$(ensure_product '미니 테이블 조명' '{"name":"미니 테이블 조명","category":"리빙","price":32000,"stock":25}')
PRODUCT_NOTEBOOK=$(ensure_product '도트 그리드 노트' '{"name":"도트 그리드 노트","category":"문구","price":6500,"stock":40}')
TSHIRT_REQUEST=$(cat <<JSON
{
  "name": "$NAME_TSHIRT",
  "category": "의류",
  "optionNames": ["색상", "사이즈"],
  "skus": [
    {"firstOptionValue": "검정", "secondOptionValue": "M", "price": 19000, "stock": 1},
    {"firstOptionValue": "검정", "secondOptionValue": "L", "price": 19000, "stock": 0},
    {"firstOptionValue": "흰색", "secondOptionValue": "M", "price": 21000, "stock": 8},
    {"firstOptionValue": "흰색", "secondOptionValue": "L", "price": 22000, "stock": 5}
  ]
}
JSON
)
PRODUCT_TSHIRT=$(ensure_product "$NAME_TSHIRT" "$TSHIRT_REQUEST")
# 12개씩 넘겨 보는 상품 목록을 재현하도록 카테고리별 고정 상품을 등록합니다.
while IFS='|' read -r name category price stock; do
  request=$(printf '{"name":"%s","category":"%s","price":%s,"stock":%s}' "$name" "$category" "$price" "$stock")
  ensure_product "$name" "$request" >/dev/null
done <<'CATALOG'
코튼 옥스퍼드 셔츠|의류|45900|24
라이트 나일론 바람막이|의류|69000|14
스트레이트 데님 팬츠|의류|49000|32
소프트 립 카디건|의류|42000|18
테리 라운지 쇼츠|의류|26000|0
컴팩트 3단 우산|패션잡화|15900|30
가죽 카드 지갑|패션잡화|29000|22
리넨 버킷햇|패션잡화|24000|12
워시드 코튼 볼캡|패션잡화|22000|34
쿠션 크루 삭스 3팩|패션잡화|12900|45
내열 유리 밀폐용기 세트|주방|27900|16
월넛 커팅 보드|주방|25000|9
실리콘 조리도구 세트|주방|19800|20
드립 커피 서버|주방|15900|24
스테인리스 커트러리 세트|주방|23900|18
워시드 코튼 쿠션 커버|리빙|16900|15
코튼 테리 타월 세트|리빙|28000|40
모듈 수납 바스켓|리빙|18900|21
대나무 빨래 바구니|리빙|39000|8
라운드 펠트 매트|리빙|12000|26
미니 커팅 매트|문구|9500|28
클리어 메모 패드 세트|문구|6500|32
데일리 위클리 플래너|문구|12800|25
알루미늄 샤프 펜슬|문구|7900|22
가로형 데스크 캘린더|문구|11000|0
트래블 압축 파우치 세트|여행|31900|29
접이식 보스턴백|여행|34000|19
소프트 넥 필로우|여행|18900|23
실리콘 여행용 용기 세트|여행|13900|32
경량 캐리어 네임택|여행|6900|50
CATALOG

option_requests=$(python3 -c '
import json
import sys

with open(sys.argv[1], encoding="utf-8") as source:
    for item in json.load(source):
        print(json.dumps(item, ensure_ascii=False, separators=(",", ":")))
' "$(dirname "${BASH_SOURCE[0]}")/demo-option-products.json")
while IFS= read -r request; do
  name=$(printf '%s' "$request" | python3 -c 'import json,sys; print(json.load(sys.stdin)["name"])')
  ensure_product "$name" "$request" >/dev/null
done <<< "$option_requests"

PRODUCT_IDS="$PRODUCT_NORMAL,$PRODUCT_LAST_ONE,$PRODUCT_SOLD_OUT,$PRODUCT_TSHIRT,$PRODUCT_LAMP,$PRODUCT_NOTEBOOK"
EXHIBITION_PUBLISHED=$(ensure_exhibition "$TITLE_PUBLISHED" true '데모 공개 기획전')
EXHIBITION_DRAFT=$(ensure_exhibition "$TITLE_DRAFT" false '데모 초안 기획전')

setup_tmp=$(mktemp "$SETUP_FILE.XXXXXX")
printf '{"first":%s,"normal":%s,"exhibition":%s}\n' "$FIRST_ID" "$NORMAL_ID" "$EXHIBITION_PUBLISHED" > "$setup_tmp"
mv -f "$setup_tmp" "$SETUP_FILE"

cat <<SUMMARY
시드 완료(여러 번 돌려도 같은 결과입니다)
  사용자   demo-a/b/c@commerce.local (비밀번호 $PASSWORD), $ADMIN_EMAIL
  상품     $NAME_NORMAL=$PRODUCT_NORMAL, $NAME_LAST_ONE=$PRODUCT_LAST_ONE, $NAME_SOLD_OUT=$PRODUCT_SOLD_OUT, $NAME_TSHIRT=$PRODUCT_TSHIRT, 미니 테이블 조명=$PRODUCT_LAMP, 도트 그리드 노트=$PRODUCT_NOTEBOOK
  카탈로그  기본 상품 30개 · 옵션 상품 $(printf '%s\n' "$option_requests" | wc -l | tr -d ' ')개
  쿠폰     선착순(수량 3, 바로 접수)=$FIRST_ID, 일반=$NORMAL_ID
  전시     $TITLE_PUBLISHED=$EXHIBITION_PUBLISHED, $TITLE_DRAFT=$EXHIBITION_DRAFT
열기: $GATEWAY/demo/
반팔 보기: $GATEWAY/demo/?first=$FIRST_ID&normal=$NORMAL_ID&exhibition=$EXHIBITION_PUBLISHED#/product/$PRODUCT_TSHIRT
SUMMARY
