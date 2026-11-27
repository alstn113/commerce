#!/usr/bin/env python3
"""sampler 출력(epoch 지표 값)을 읽어 부하 구간의 평균·증분을 냅니다.
사용: summarize.py 샘플파일 유휴기준선끝epoch 본실행시작epoch
부하 구간 = 결제 확정(200) 건수가 늘기 시작한 초 ~ 마지막으로 늘어난 초.
유휴 기준선 = 샘플 시작 3초 뒤 ~ 부하 시작 전까지의 증분률(스케줄러·릴레이 등 요청 외 사용량을 뺌).
"""
import re, sys, collections
rows = collections.defaultdict(dict)  # name -> t -> value
for line in open(sys.argv[1]):
    m = re.match(r'(\d+) (\w+)(\{.*\})? (\S+)$', line.rstrip())
    if not m: continue
    t, name, lab, v = int(m[1]), m[2], m[3] or '', float(m[4])
    if name == 'http_server_requests_seconds_count':
        if 'status="200"' not in lab: continue
        name = 'confirm200'
    rows[name][t] = rows[name].get(t, 0) + v if name == 'confirm200' else v
conf = rows['confirm200']; ts = sorted(conf)
c0 = conf[ts[0]]
mark = int(sys.argv[3])  # 측정 판(k6 본 실행) 시작 epoch. 워밍업 구간을 빼려고 이 뒤의 첫 증가를 부하 시작으로 본다
prev = dict(zip(ts[1:], ts))
start = next((t for t in ts[1:] if t > mark and conf[t] > conf[prev[t]]), None)
# 마지막으로 늘어난 초
last = start
for a, b in zip(ts, ts[1:]):
    if b > mark and conf[b] > conf[a]: last = b
end = last
def avg(name, a, b):
    xs = [v for t, v in rows[name].items() if a <= t <= b]
    return sum(xs) / len(xs) if xs else float('nan')
def delta(name, a, b):
    return rows[name][b] - rows[name][a]
first = min(rows['hikaricp_connections_active'])
base_a, base_b = first + 3, int(sys.argv[2])
flows = conf[end] - conf[prev[start]]
span = end - start + 1
print(f"부하 구간 {span}초, 확정(200) {flows:.0f}건 = {flows/span:.1f}건/초")
print(f"풀 최대 {avg('hikaricp_connections_max', start, end):.0f}")
for n in ('hikaricp_connections_active', 'hikaricp_connections_pending', 'hikaricp_connections_idle',
          'tomcat_threads_busy_threads', 'tomcat_threads_current_threads', 'process_cpu_usage', 'system_cpu_usage'):
    print(f"평균 {n} = {avg(n, start, end):.3f}")
for base in ('hikaricp_connections_usage_seconds', 'hikaricp_connections_acquire_seconds'):
    dc = delta(base + '_count', prev[start], end); ds = delta(base + '_sum', prev[start], end)
    bspan = base_b - base_a
    if bspan >= 3:
        rc = delta(base + '_count', base_a, base_b) / bspan; rs = delta(base + '_sum', base_a, base_b) / bspan
    else:
        rc = rs = 0
    adj_c = dc - rc * span; adj_s = ds - rs * span
    print(f"{base}: 부하 구간 count={dc:.0f} sum={ds*1000:.0f}ms (평균 {ds/dc*1000:.2f}ms) | 유휴 {rc:.1f}회/초 {rs*1000:.1f}ms/초(기준선 {bspan}초)")
    print(f"  기준선 뺀 값: 흐름당 {adj_c/flows:.2f}회, 흐름당 합 {adj_s/flows*1000:.2f}ms, 회당 {adj_s/adj_c*1000:.2f}ms | 기준선 안 뺀 값: 흐름당 {dc/flows:.2f}회, 흐름당 {ds/flows*1000:.2f}ms")
