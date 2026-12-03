---
status: proposed
date: 2026-11-30
---

# 0006. AWS에 놓는다면 서비스는 ECS on Fargate를 기본값으로 한다

[← ADR 목록](../adr/) · [배치 설계: 05 AWS 배포 →](../architecture/05-deployment-aws.md)

> **결론:** AWS에 놓는다면 컨테이너 실행 환경은 ECS on Fargate를 기본값으로 둡니다. 혼자 운영하는 jar 7개(실행 단위도 7개)에는 운영 부담이 낮은 쪽이 맞고, AWS 전용이라는 약점은 학습용이라 받아들입니다. **배포하지 않았고 시험·측정도 없어 `proposed`입니다.** 학습 목표가 Kubernetes 운영이면 EKS로 뒤집습니다.

## 배경과 문제 (Context and Problem Statement)

- 트래픽 단계와 무관합니다. 처리량이 아니라 「누가 운영하나」와 「이식성이 필요한가」를 정하는 결정입니다([트래픽 가정](../traffic-assumptions.md)).
- jar 7개 = 실행 단위 7개입니다. 서비스마다 `boot` jar 하나가 HTTP·스케줄러·Kafka 소비자를 모두 돌립니다([02](../architecture/02-containers.md), [05](../architecture/05-deployment-aws.md)).
- 지금은 이미지 정의(Dockerfile)·CI·배포 정의가 없어서 오케스트레이터부터 정해야 합니다.

## 결정 기준 (Decision Drivers)

- 혼자(와 에이전트)가 운영하는 부담, AWS 전용을 받아들일 수 있는가, 태스크 크기 한도 안에 드는가(크기는 측정하지 않았음 `[판단]`)
- 어느 쪽이든 따로 풀어야 하는 이 저장소의 제약: 관리 포트를 보안 그룹으로 수집기에서만 닿게 하기, 서비스 사이 주소([ADR 0009](0009-ecs-service-connect-for-internal-calls.md)), 롤링 배포 중 display 대수와 order의 display 몫을 함께 정하기([근거](../../.claude/rules/architecture-messaging.md#전시-읽기의-장애-대응): 한 order 태스크에 display 호출이 동시에 3건 닿으면 503이라 `maximumPercent` 150%와 `display-concurrency` 3을 같이 봄)

## 고려한 선택지 (Considered Options)

- **A. ECS on Fargate.** 좋음: 인스턴스 관리가 없고 AWS 문서가 낮은 운영 부담을 이유로 권함. 나쁨: AWS 전용, 태스크 한도 32 vCPU·244 GiB(Linux)·GPU 없음(이 프로젝트에는 문제가 안 될 것으로 봄 `[판단]`)
- **B. EKS(Auto Mode 또는 관리형 노드 그룹).** 좋음: Kubernetes API·이식성, 경험이 있으면 유리. 나쁨: 클러스터 요금이 따로 붙고 마이너 버전 업그레이드를 따라가야 함(문서가 연 3회 안팎이라고 적음)
- **C. ECS on EC2(관리형 인스턴스 포함).** 좋음: 인스턴스 종류·크기를 고름. 나쁨: 인스턴스 패치·확장을 직접 하거나(관리형은 관리 요금 추가) 필요한 이유가 없음

## 결정 (Decision Outcome)

고른 선택지: "A. ECS on Fargate". 이유: 운영 부담이 가장 낮고, 이식성·Kubernetes 생태계가 필요한 이유가 없으며, 서비스 7개에 클러스터 운영·업그레이드 부담을 더할 까닭이 없습니다. B는 학습 목표가 Kubernetes일 때, C는 Fargate 한도나 특정 인스턴스가 필요할 때 다시 봅니다.

### 결과 (Consequences)

- 좋은 점: 서비스마다 ECS 서비스 하나로 끝나고 롤링 배포·확장을 ECS가 맡습니다. 요금은 태스크에 요청한 vCPU·메모리 기준입니다.
- 배치 전제: 학습용이지만 대규모 트래픽 커머스의 AWS 운영을 가정하므로 실행 단위 7개를 모두 2대 이상(합 14대), 2 AZ로 시작합니다. 롤링 배포(`maximumPercent` 200%)에서는 태스크가 1대여도 잠깐 겹치므로 상시 배치는 락·임대를 둡니다(태스크마다 자기 캐시를 채우는 display 예열만 예외). 소비 지연으로는 태스크를 늘리지 않고(소비자가 파티션 수를 넘으면 놀고 리밸런스만 늘어남) HTTP 부하로만 늘립니다. HTTP와 배치를 따로 늘려야 할 만큼 자원을 다투면 그 서비스만 `boot-api`·`boot-worker` 실행 모듈로 나눕니다. 일일 대사·전량 재색인 같은 긴 배치는 API·소비자와 자원을 다투거나 `lockAtMostFor`를 넘길 때만 EventBridge Scheduler → ECS RunTask로 옮깁니다(1~10초 주기 배치는 정밀도 60초라 못 옮김). 근거와 출처는 [05](../architecture/05-deployment-aws.md)의 2절·4절입니다.
- 나쁜 점: AWS에 묶입니다. 이미지, 헬스 체크 경로, 지표 수집 사이드카, 실제 PG 설정은 이 결정으로 사라지지 않습니다.

### 확인 방법 (Confirmation)

`accepted`로 올리는 조건은 둘입니다. ① order api 하나를 Fargate에 올려 Aurora·MSK에 붙이고 주문 API가 응답함([05](../architecture/05-deployment-aws.md)의 「모호함」 중 PG·헬스 체크·MSK 항목을 먼저 풂) ② 서비스 하나의 실제 vCPU·메모리 사용을 재서 태스크 크기를 정함.

## 재검토 (2026-12-03): 실행 단위 10개 → 7개

ECS on Fargate라는 결정은 그대로이고, 그 위에 올리는 실행 단위만 바뀌었습니다. 위 본문은 바뀐 내용으로 고쳐 두었습니다.

| | 처음(2026-11-30) | 지금 |
|---|---|---|
| 실행 단위 | jar 7개 / 실행 단위 10개. order·coupon·catalog는 같은 jar를 Spring 프로필 `api`·`worker`로 나눠 ECS 서비스 둘로 띄움 | jar 7개 = 실행 단위 7개. 서비스마다 `boot` jar 하나를 ECS 서비스 하나로 띄우고, 태스크 하나가 HTTP·스케줄러·Kafka 소비자를 모두 돌림 |
| 시작 태스크 | 10개 × 2대 = 20대 | 7개 × 2대 = 14대 |
| 소비자 확장 | 소비자 worker를 소비 지연으로 오토스케일, 상한은 파티션 수 | 소비 지연으로는 늘리지 않고 HTTP 부하로만 늘림 |

- **이유:** 역할 프로필을 없애고 presentation을 `api`·`worker` 모듈로 나눴습니다([ADR 0011](0011-keep-core-infra-app-with-archunit.md) 재검토 절). 이제 jar 하나를 역할별로 따로 띄울 방법이 없습니다.
- **소비자 수 계산:** 리스너가 모두 `concurrency = 3`이고 토픽은 모두 파티션 3개입니다. 그래서 서비스 태스크 2대면 소비 그룹마다 소비자 6개 중 3개가 놉니다. HTTP 부하로 N대가 되면 그룹마다 3N개 중 3N − 3개가 놀고, 늘고 줄 때마다 그 서비스의 모든 그룹(order 1개, coupon 2개, catalog 2개, notification 1개)이 리밸런스합니다. 소비 처리량이 모자라면 태스크가 아니라 파티션 수를 늘리고, `태스크 수 × concurrency ≥ 파티션 수`를 지킵니다([05](../architecture/05-deployment-aws.md) 2절).
- **다시 나누는 조건:** 한 태스크에서 배치·소비자가 API와 CPU·메모리·DB 풀을 다투는 것이 측정으로 보이거나, 위 리밸런스 비용이 문제가 되면 그 서비스만 `boot`를 `boot-api`·`boot-worker` 두 실행 모듈로 쪼갭니다. 그러면 ECS 서비스가 둘이 되어 실행 단위는 7개보다 늘고, `boot-worker` 쪽 태스크 수는 `× concurrency`가 파티션 수에 맞게 고정합니다.

## 한계와 더 볼 것 (More Information)

- 비용은 요금표를 열지 않아 비교하지 않았고, 성능·크기도 측정하지 않았습니다.
- 근거 문서: [컨테이너 서비스 선택](https://docs.aws.amazon.com/decision-guides/latest/containers-on-aws-how-to-choose/choosing-aws-container-service.html)(ECS·EKS·Fargate 비교와 한도). 코드 위치: 서비스 진입점 `services/*/boot`, 컨트롤러 `services/*/api`, 스케줄러·소비자 `services/*/worker`([서버 분리](../../.claude/rules/architecture-edge.md#서버-분리와-내부-호출)).
