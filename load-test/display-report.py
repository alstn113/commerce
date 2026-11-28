#!/usr/bin/env python3
"""k6 summary JSON 한 개를 한 줄로 줄입니다.
사용: display-report.py LABEL SUMMARY_JSON TARGET_RATE DURATION_SECONDS ORDER_BEFORE ORDER_AFTER [CPU_TEXT]
ORDER_*: 두 인스턴스의 display_order_lookups_total 합(조회 전·후)."""
import json
import sys

label, path, target, seconds, before, after = sys.argv[1], sys.argv[2], float(sys.argv[3]), float(sys.argv[4]), float(sys.argv[5]), float(sys.argv[6])
cpu_text = (" " + sys.argv[7]) if len(sys.argv) > 7 else ""
metrics = json.load(open(path))["metrics"]
duration = metrics["http_req_duration"]
iterations = metrics["iterations"]
dropped = metrics.get("dropped_iterations", {}).get("count", 0)
failed = metrics["http_req_failed"].get("value", 0.0)
achieved = iterations["rate"]
valid = achieved >= target * 0.98 and dropped <= max(1, 0.02 * target * seconds)
lookups = (after - before) / seconds
print(
    f"{label}: 목표 {target:.0f}/s 달성 {achieved:.0f}/s({achieved / target * 100:.0f}%) dropped={dropped:.0f} "
    f"p99={duration['p(99)']:.1f}ms avg={duration['avg']:.1f}ms max={duration['max']:.0f}ms 오류율={failed * 100:.3f}% "
    f"order 조회={lookups:.2f}/s {'유효' if valid else '무효(도착률<98%)'}{cpu_text}"
)
