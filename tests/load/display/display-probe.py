#!/usr/bin/env python3
"""전시 조회 한 지면을 1초마다 읽어 상태 전이를 시각 순서로 출력합니다(M5의 경계 확인용).
사용: display-probe.py URL EXHIBITION_ID SECONDS
출력: 상태가 바뀔 때마다 시작 뒤 초·상태·version·관측 나이(now - asOf, 초), 끝에 soldOut이 null이 된 첫 시점(시작 뒤 초, 그때 카드 나이)과
첫 비200 시점(시작 뒤 초, 그때 마지막 정상 카드의 나이)."""
import json
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime

url, exhibition_id, seconds = sys.argv[1], sys.argv[2], int(sys.argv[3])
started = time.time()
last_state = None
first_null = None
first_failure = None
last_as_of = None
while time.time() - started < seconds:
    tick = time.time()
    status, version, age, sold_out_null = 0, None, None, False
    try:
        with urllib.request.urlopen(f"{url}/api/v1/display/exhibitions/{exhibition_id}", timeout=3) as response:
            status = response.status
            body = json.loads(response.read())
            version = body["version"]
            as_of = datetime.fromisoformat(body["asOf"].replace("Z", "+00:00")).timestamp()
            age = time.time() - as_of
            last_as_of = as_of
            items = [item for section in body["sections"] for item in section["items"]]
            sold_out_null = bool(items) and all(item["soldOut"] is None for item in items)
    except urllib.error.HTTPError as error:
        status = error.code
    except Exception:
        status = -1
    elapsed = tick - started
    state = (status, sold_out_null)
    if state != last_state:
        age_text = "-" if age is None else f"{age:.1f}s"
        print(f"t={elapsed:6.1f}s status={status} version={version} cardAge={age_text} soldOutNull={sold_out_null}", flush=True)
        last_state = state
    if sold_out_null and first_null is None:
        first_null = (elapsed, age)
    if status != 200 and first_failure is None and last_as_of is not None:
        first_failure = (elapsed, time.time() - last_as_of)
    time.sleep(max(0.0, 1.0 - (time.time() - tick)))
print(f"first_soldOut_null: {first_null}")
print(f"first_non_200: {first_failure}")
