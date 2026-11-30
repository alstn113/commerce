#!/usr/bin/env python3
"""first-come-coupon.sh 출력 폴더를 읽어 응모 구간·소비(발급) 속도·소비자 지연·건당 시간을 냅니다."""
import json, re, sys, os
d = sys.argv[1]
k = json.load(open(f'{d}/k6.json'))['metrics']
g = lambda m, key: k.get(m, {}).get(key)
print(f"응모(k6): 반복 {g('iterations','count')}회 = {g('iterations','rate'):.1f}/초, 202 {g('accepted','count')}, 그 밖 {g('other_status','count')}, 드롭 {g('dropped_iterations','count')}, http p99 {g('http_req_duration','p(99)'):.0f}ms")
import collections
buckets = collections.Counter()
for l in open(f'{d}/issued-per-second.txt'):
    if l.strip():
        a, b = l.split(); buckets[int(float(a))] += int(b)
per = sorted(buckets.items())
tot = sum(c for _, c in per)
span = per[-1][0] - per[0][0] + 1
print(f"발급: {tot}건, {span}초 동안 평균 {tot/span:.1f}건/초 (첫 초 {per[0][1]}, 마지막 초 {per[-1][1]})")
mid = [c for _, c in per[2:-2]] or [c for _, c in per]
print(f"  가운데 초들(앞뒤 2초 제외): 평균 {sum(mid)/len(mid):.1f} 최소 {min(mid)} 최대 {max(mid)}")
rows = []
for l in open(f'{d}/monitor.txt'):
    p = l.split(' | ')
    if len(p) < 3: continue
    t = float(p[0]); st = dict(re.findall(r'(\w+):(\d+)', p[1]))
    cnt = sum(float(v) for v in re.findall(r'spring_kafka_listener_seconds_count\s*\S*\s+([\d.E+-]+)', p[2]))
    sm = sum(float(v) for v in re.findall(r'spring_kafka_listener_seconds_sum\s*\S*\s+([\d.E+-]+)', p[2]))
    lag = [float(v) for v in re.findall(r'records_lag\s*\S*\s+([\d.E+-]+)', p[2])]
    rows.append((t, int(st.get('ACCEPTED', 0)), int(st.get('ISSUED', 0)), cnt, sm, max(lag) if lag else None))
peak = max(rows, key=lambda r: r[1])
print(f"ACCEPTED(응모 기록됐고 아직 발급 안 됨) 최대 {peak[1]} (t={peak[0]-rows[0][0]:.0f}초째), Kafka records_lag 최대 {max((r[5] for r in rows if r[5] is not None), default=None)}")
c0 = next((r for r in rows if r[3] > 0), rows[0]); c1 = rows[-1]
if c1[3] > c0[3]:
    print(f"소비자 건당 시간(spring_kafka_listener 평균): {(c1[4]-c0[4])/(c1[3]-c0[3])*1000:.2f}ms, 처리 {c1[3]-c0[3]:.0f}건 (기록 구간 {c1[0]-c0[0]:.0f}초)")
print(f"기록 구간 마지막: ACCEPTED {rows[-1][1]} ISSUED {rows[-1][2]}")
