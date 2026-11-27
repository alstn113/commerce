#!/usr/bin/env python3
"""series.txt(0.25초 간격 상태별 건수)에서 PAYING 이 줄기 시작한 시각 ~ 0이 된 시각을 구해 건당 시간을 냅니다."""
import re, sys
d, n = sys.argv[1], int(sys.argv[2])
rows = []
for l in open(f'{d}/series.txt'):
    t, rest = l.split(' ', 1)
    st = dict(re.findall(r'(\w+):(\d+)', rest))
    rows.append((float(t), int(st.get('PAYING', 0)) + int(st.get('UNKNOWN', 0)), int(st.get('APPROVED', 0)), int(st.get('CLOSED', 0))))
first = next(r for r in rows if r[1] < n)       # 처음으로 처리된 건이 생긴 시각
last = next(r for r in rows if r[1] == 0)
dur = last[0] - first[0]
done = n - first[1]
print(f"대사 N={n}건: 첫 건 처리 {first[0]:.2f}(첫 표본 남은 {first[1]}) → 끝 {last[0]:.2f}, {dur:.1f}초 (표본 간격 0.25초)")
print(f"  건당 {dur/(n-1)*1000:.0f}ms → 초당 {(n-1)/dur:.2f}건 (첫 건 이후 n-1건 기준)")
print(f"  끝 상태: APPROVED {last[2]} CLOSED {last[3]}")
