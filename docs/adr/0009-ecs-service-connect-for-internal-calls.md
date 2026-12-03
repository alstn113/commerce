---
status: proposed
date: 2026-11-30
---

# 0009. 서비스 사이 호출은 ECS Service Connect

[← ADR 목록](../adr/) · [배치 설계: 05 AWS 배포 →](../architecture/05-deployment-aws.md)

> **결론:** AWS에 놓는다면 서비스 사이 동기 호출은 ECS Service Connect 이름(`http://order:8080`)으로 하고, 서비스별 내부 로드밸런서는 두지 않습니다. 공개 ALB는 gateway 앞에만 둡니다. 앱은 서비스마다 주소 하나만 설정으로 받고(`gateway.upstream.<서비스>` 등) 디스커버리·`lb://` 코드가 없습니다. **배포하지 않았고 프록시 타임아웃·재시도 같은 동작을 올려 보지 않아 `proposed`입니다.**

## 배경과 문제 (Context and Problem Statement)

- gateway는 `lb://<서비스>`와 정적 인스턴스 목록(`simple` 디스커버리)으로 업스트림을 가리켰습니다. 인스턴스를 찾는 척만 하는 설정이었고 헬스 체크가 없어 죽은 인스턴스도 몫을 받았습니다([알려진 한계](../../.claude/rules/architecture-edge.md#알려진-한계)).
- 05의 첫 초안은 서비스마다 내부 로드밸런서를 두고 그 주소를 업스트림에 적는 것이었습니다.
- 동기 내부 호출은 gateway → 서비스 6개, order → coupon(쿠폰 예약·할인액 조회), catalog·display → order(`/internal/**`), order·coupon·notification·display → user(JWKS), notification → user(메일 수신 주소 조회)입니다([02](../architecture/02-containers.md) 3절). 서비스 사이 클라이언트(order·catalog·display)는 원래 주소 하나(`base-url`)만 받았고 목록은 gateway에만 있었습니다.

## 결정 기준 (Decision Drivers)

- 앱에 디스커버리 코드를 두지 않고 설정의 주소 하나로 끝낼 것
- 인스턴스 고르기와 실패한 인스턴스 피하기를 플랫폼이 맡을 것
- 서비스마다 로드밸런서를 늘리지 않을 것
- 앱이 정한 타임아웃(gateway 30초)을 바꾸지 않고, 결제 승인 POST에 앱이 모르는 재시도가 끼지 않을 것

## 고려한 선택지

| 방식 | 판단 근거 |
|---|---|
| ECS Service Connect | 앱은 서비스 이름과 포트만 알면 되고 프록시가 인스턴스를 선택합니다. 별도 서비스 요금은 없지만 같은 네임스페이스에 가입해야 하며, 사이드카가 태스크 자원을 사용합니다. |
| 서비스별 내부 ALB | 호출자는 사이드카 없이 연결할 수 있고 ALB가 대상의 상태를 검사합니다. 이 설계에서는 내부 ALB 6개와 리스너·보안 그룹을 관리해야 합니다. |
| Cloud Map DNS | 태스크에 직접 연결할 수 있습니다. 다만 DNS에 이미 사라진 태스크가 남을 수 있어 앱이 연결 실패와 재시도를 처리해야 합니다. |
| VPC Lattice | 여러 VPC·계정·클러스터에 걸쳐 라우팅하고 IAM 인증 정책을 적용할 수 있습니다. 현재 가정은 단일 VPC·클러스터라 대상 그룹을 추가해 얻는 이득이 작습니다. |

## 결정 (Decision Outcome)

AWS 배포안에서는 ECS Service Connect를 사용하고 공개 ALB는 gateway 앞에만 둡니다. 서비스별 내부 ALB를 운영하거나 각 앱이 인스턴스를 찾도록 만들지 않아도 되기 때문입니다. 세부 구성과 근거는 [AWS 배포 설계](../architecture/05-deployment-aws.md)에 있습니다.

- 네임스페이스 하나. 받는 서비스 6개(user·order·coupon·notification·catalog·display)는 client-server로 엔드포인트를 만들고, gateway는 client입니다. 서비스마다 ECS 서비스가 하나라 catalog의 재색인·랭킹 재구축이 order를 부르는 것도 catalog 서비스의 client 쪽에서 나갑니다 `[판단]`.
- 앱 변경: gateway의 `lb://`·정적 인스턴스 목록·`spring-cloud-starter-loadbalancer`를 지우고 서비스마다 `gateway.upstream.<서비스>` 주소 하나로 바꿨습니다(기본값은 로컬 포트, ECS에서는 `GATEWAY_UPSTREAM_ORDER=http://order:8080`처럼 덮어씀). order·catalog·display의 내부 클라이언트 설정은 이미 주소 하나여서 키를 바꾸지 않고 값만 배포 설정이 정합니다.

### 결과 (Consequences)

- 좋은 점: 앱에서 디스커버리·로드밸런서 의존이 빠지고, 서비스별 내부 ALB 6개가 필요 없으며, 공개 ALB는 gateway 앞 하나입니다. 로컬은 지금처럼 `localhost:포트`로 돕니다.
- 나쁜 점:
  - 프록시 사이드카가 태스크마다 붙어 CPU·메모리가 더 듭니다. 문서 권장은 태스크에 256 CPU 단위와 64 MiB 이상을 더하는 것이고, 시작 개수로는 태스크 14개(서비스 7개 × 2) 모두에 붙어 최소 3.5 vCPU·896 MiB입니다(계산일 뿐 측정하지 않음).
  - 부르는 쪽은 모두 같은 네임스페이스의 Service Connect 서비스여야 합니다. 운영 스크립트·부하 도구·단독 태스크는 이름으로 서비스를 못 부릅니다.
  - 엔드포인트를 만들거나 바꾸면 부르는 서비스를 다시 배포해야 이름을 풀 수 있어서, 받는 서비스를 먼저·gateway를 마지막에 올려야 합니다.
  - 프록시 요청 타임아웃 기본값이 15초라 gateway의 `response-timeout` 30초보다 짧습니다. 받는 서비스의 포트 매핑에 `appProtocol: http`를 명시하고(생략하면 TCP라 요청별 타임아웃을 못 줌, 바꾸려면 서비스를 지우고 다시 배포) 그 Service Connect 서비스의 `timeout.perRequestTimeoutSeconds`를 30초 이상으로 줘야 앱의 타임아웃이 그대로 지켜집니다(05의 출처 38·39).
  - 프록시 재시도(연결 실패 2회)가 응답 단위 재시도까지 포함하는지는 문서에서 확인하지 못했습니다. 결제 승인 POST 때문에 gateway에 `Retry` 필터를 두지 않았으므로 올려서 확인해야 합니다.
  - gateway가 서비스마다 주소 하나만 알아서, 로컬에서 같은 서비스를 여러 대 띄워도 gateway는 한 대만 봅니다(e2e의 두 번째 order·display는 시험이 직접 부름).

### 확인 방법 (Confirmation)

`accepted`로 올리는 조건은 셋입니다. ① gateway와 order를 같은 네임스페이스에 올려 `http://order:8080`으로 주문 API가 응답함 ② 결제 승인 같은 30초 안팎 요청이 프록시 타임아웃에 잘리지 않고, 응답 5xx가 재시도되지 않음을 직접 확인함 ③ 사이드카를 포함한 태스크 크기를 정함([05](../architecture/05-deployment-aws.md)). 로컬에서는 `GatewayRoutesTest`가 라우트마다 어느 `gateway.upstream.*` 주소로 가는지, `GatewayApiTest` 등이 주소를 실행 인수로 받아 스텁으로 보내는지 지킵니다.

## 재검토 (2026-12-03): 서비스마다 ECS 서비스 하나

Service Connect라는 결정은 그대로이고, 네임스페이스에 넣는 ECS 서비스 목록만 바뀌었습니다. 위 본문은 바뀐 내용으로 고쳐 두었습니다.

| | 처음 | 지금 |
|---|---|---|
| 받는 쪽(client-server) | user·`order-api`·`coupon-api`·notification·`catalog-api`·display | user·order·coupon·notification·catalog·display |
| 부르기만 하는 쪽(client) | gateway, `catalog-worker`(재색인·랭킹 재구축이 order를 부름) | gateway. catalog의 order 호출은 catalog 서비스에서 나감 |
| 가입하지 않음 | `order-worker`·`coupon-worker`(내부 HTTP를 부르지 않음) | 없음 |
| 프록시가 붙는 태스크 | 16개, 최소 4 vCPU·1,024 MiB | 14개(7 × 2), 최소 3.5 vCPU·896 MiB |

- **이유:** 역할 프로필이 없어져 서비스마다 실행 jar와 ECS 서비스가 하나가 됐습니다([ADR 0006](0006-aws-compute-ecs-fargate.md) 재검토 절, [ADR 0011](0011-keep-core-infra-app-with-archunit.md)). 받는 이름(`http://order:8080` 등)과 앱 설정 키는 처음부터 서비스 이름이라 바뀌지 않았습니다.
- **나중에 `boot-api`·`boot-worker`로 쪼개면:** 받는 이름은 `-api` 쪽 ECS 서비스가 계속 가집니다(예: order의 `boot-api`가 `http://order:8080`). `-worker` 쪽은 내부 HTTP를 부를 때만 client로 가입하고(catalog 재색인·재구축), 아니면 가입하지 않습니다. 처음 설계의 표와 같은 모양입니다.

## 한계와 더 볼 것 (More Information)

- 같은 AZ로 우선 라우팅하려면 AZ 수의 두 배만큼 엔드포인트가 필요합니다. 설계 당시에는 서비스당 태스크가 2개여서 이 조건을 충족하지 못했습니다. 프록시 TLS에는 AWS Private CA와 `awsvpc` 네트워크 모드가 필요합니다. [배포 설계의 출처 17·18](../architecture/05-deployment-aws.md#4-출처--aws-공식-문서와-라이브러리-문서)
- AWS에서 프록시 동작과 Netty의 이름 해석을 검증하거나, 내부 ALB·VPC Lattice와 비용을 비교하지 않았습니다.
- 로컬 업스트림 설정은 [gateway 설정 파일](../../services/gateway/boot/src/main/resources/application.yml)에 있습니다. `GatewayEnv`와 `E2eEnv`가 시험에 쓸 주소를 지정합니다.
