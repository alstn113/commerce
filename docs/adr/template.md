---
status: accepted # proposed | accepted | rejected | deprecated | superseded by NNNN
date: YYYY-MM-DD
---

# NNNN. 무엇을 정했나 (짧은 제목, 고른 방향이 드러나게)

<!-- 형식: MADR 4.0(https://adr.github.io/madr/)을 한국어로 옮긴 것. 섹션 이름 옆 괄호가 MADR 원래 이름입니다.
     파일 이름: NNNN-영어-소문자-대시.md, 번호는 순서대로 쓰고 다시 쓰지 않습니다. 뒤집힌 결정은 지우지 않고 status를 superseded로 바꿉니다.
     필수: 배경과 문제 · 고려한 선택지 · 결정. 나머지는 쓸 내용이 있을 때만. -->

## 배경과 문제 (Context and Problem Statement)

어떤 상황에서 무엇이 문제였는지 두세 문장. 트래픽 단계는 [트래픽 가정](../traffic-assumptions.md)의 단계로 적고, 관찰한 신호(측정값·장애 재현)가 있으면 원천 파일과 함께.

## 결정 기준 (Decision Drivers)

- 지켜야 했던 것(정합성, 지연, 운영 부담 등)

## 고려한 선택지 (Considered Options)

- A. …
- B. …
- C. …

## 결정 (Decision Outcome)

고른 선택지: "B. …". 이유: 결정 기준 중 무엇을 만족하고 다른 선택지는 무엇을 못 했는지.

### 결과 (Consequences)

- 좋은 점: …
- 나쁜 점: …

### 확인 방법 (Confirmation)

결정이 지켜지는지 무엇으로 확인하나. 시험 이름·부하 시험 결과·지표를 저장소 안 경로와 함께. 수치는 측정 조건(노트북 1대, 가짜 PG 등)을 붙입니다.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. …

- 좋음: …
- 나쁨: …

### B. …

- 좋음: …
- 나쁨: …

## 한계와 더 볼 것 (More Information)

- 측정하지 않은 것, 가정에 기댄 것, 나중에 다시 볼 조건
- 코드 위치: `services/...`
