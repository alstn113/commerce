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
- 동기 내부 호출은 gateway → 서비스 6개, order → coupon(reserve), catalog·display → order(`/internal/**`), order·coupon·notification·display → user(JWKS)입니다([02](../architecture/02-containers.md) 3절). 서비스 사이 클라이언트(order·catalog·display)는 원래 주소 하나(`base-url`)만 받았고 목록은 gateway에만 있었습니다.

## 결정 기준 (Decision Drivers)

- 앱에 디스커버리 코드를 두지 않고 설정의 주소 하나로 끝낼 것
- 인스턴스 고르기와 실패한 인스턴스 피하기를 플랫폼이 맡을 것
- 서비스마다 로드밸런서를 늘리지 않을 것
- 앱이 정한 타임아웃(gateway 30초)을 바꾸지 않고, 결제 승인 POST에 앱이 모르는 재시도가 끼지 않을 것

## 고려한 선택지 (Considered Options)

- **A. ECS Service Connect.** 좋음: 짧은 이름과 표준 포트, 프록시가 라운드 로빈·실패 연결 회피·연결 재시도를 맡고 추가 요금이 없음(프록시 자원은 태스크가 나눠 씀). 나쁨: 태스크마다 사이드카가 붙고 부르는 쪽이 모두 같은 네임스페이스에 가입해야 함.
- **B. 서비스별 내부 ALB.** 좋음: 사이드카가 없고 네임스페이스 가입 없이 어디서든 부를 수 있음, 능동 헬스 체크 `[판단]`. 나쁨: 서비스마다(이 설계는 6개) 로드밸런서와 리스너·보안 그룹을 만들고, 호출마다 홉이 하나 늘며, 요금표를 열지 않아 비용은 비교하지 못함.
- **C. Cloud Map DNS만(ECS 서비스 디스커버리).** 좋음: 프록시 없이 태스크로 바로 가서 지연이 낮고 서비스마다 보안 그룹을 따로 줌. 나쁨: 재시도와 연결 실패 처리를 앱이 해야 하고 DNS 캐시 때문에 사라진 태스크로 갈 수 있음.
- **D. VPC Lattice.** 좋음: 클러스터·VPC·계정을 넘는 연결, IAM 인증 정책, 경로·헤더 라우팅. 나쁨: 대상 그룹 등 새 리소스가 늘고, 이 저장소는 클러스터·VPC가 하나라 얻는 것이 적음 `[판단]`. 요금표를 열지 않음.

## 결정 (Decision Outcome)

고른 선택지: "A". 이유: 앱은 주소 하나만 알면 되고 인스턴스 선택·실패 회피·재시도가 프록시 설정으로 끝나며, 로드밸런서를 서비스 수만큼 늘리지 않습니다. B는 서비스가 늘수록 로드밸런서가 늘고, C는 재시도와 실패 처리를 앱에 되돌려 주며, D는 지금 필요한 범위(단일 VPC)를 넘습니다. 근거 문서는 [05의 출처 14~21](../architecture/05-deployment-aws.md#4-출처--모두-aws-공식-문서)입니다.

구성은 05 「서비스 사이 호출」이 정본이고 요약은 아래와 같습니다.

- 네임스페이스 하나. 받는 서비스(user·order-api·coupon-api·notification·catalog-api·display)는 client-server로 엔드포인트를 만들고, gateway와 catalog-worker는 client입니다. order-worker·coupon-worker는 내부 HTTP를 부르지 않아 가입하지 않습니다 `[판단]`.
- 앱 변경: gateway의 `lb://`·정적 인스턴스 목록·`spring-cloud-starter-loadbalancer`를 지우고 서비스마다 `gateway.upstream.<서비스>` 주소 하나로 바꿨습니다(기본값은 로컬 포트, ECS에서는 `GATEWAY_UPSTREAM_ORDER=http://order:8080`처럼 덮어씀). order·catalog·display의 내부 클라이언트 설정은 이미 주소 하나여서 키를 바꾸지 않고 값만 배포 설정이 정합니다.

### 결과 (Consequences)

- 좋은 점: 앱에서 디스커버리·로드밸런서 의존이 빠지고, 서비스별 내부 ALB 6개가 필요 없으며, 공개 ALB는 gateway 앞 하나입니다. 로컬은 지금처럼 `localhost:포트`로 돕니다.
- 나쁜 점:
  - 프록시 사이드카가 태스크마다 붙어 CPU·메모리가 더 듭니다. 문서 권장은 태스크에 256 CPU 단위와 64 MiB 이상을 더하는 것이고, 시작 개수로는 16개 태스크(order-worker·coupon-worker는 가입하지 않음)에서 최소 4 vCPU·1,024 MiB입니다(계산일 뿐 측정하지 않음).
  - 부르는 쪽은 모두 같은 네임스페이스의 Service Connect 서비스여야 합니다. 운영 스크립트·부하 도구·단독 태스크는 이름으로 서비스를 못 부릅니다.
  - 엔드포인트를 만들거나 바꾸면 부르는 서비스를 다시 배포해야 이름을 풀 수 있어서, 받는 서비스를 먼저·gateway를 마지막에 올려야 합니다.
  - 프록시 요청 타임아웃 기본값이 15초라 gateway의 `response-timeout` 30초보다 짧습니다. 받는 서비스의 포트 매핑에 `appProtocol: http`를 명시하고(생략하면 TCP라 요청별 타임아웃을 못 줌, 바꾸려면 서비스를 지우고 다시 배포) 그 Service Connect 서비스의 `timeout.perRequestTimeoutSeconds`를 30초 이상으로 줘야 앱의 타임아웃이 그대로 지켜집니다(05의 출처 38·39).
  - 프록시 재시도(연결 실패 2회)가 응답 단위 재시도까지 포함하는지는 문서에서 확인하지 못했습니다. 결제 승인 POST 때문에 gateway에 `Retry` 필터를 두지 않았으므로 올려서 확인해야 합니다.
  - gateway가 서비스마다 주소 하나만 알아서, 로컬에서 같은 서비스를 여러 대 띄워도 gateway는 한 대만 봅니다(e2e의 두 번째 order·display는 시험이 직접 부름).

### 확인 방법 (Confirmation)

`accepted`로 올리는 조건은 셋입니다. ① gateway와 order-api를 같은 네임스페이스에 올려 `http://order:8080`으로 주문 API가 응답함 ② 결제 승인 같은 30초 안팎 요청이 프록시 타임아웃에 잘리지 않고, 응답 5xx가 재시도되지 않음을 직접 확인함 ③ 사이드카를 포함한 태스크 크기를 정함([05](../architecture/05-deployment-aws.md)). 로컬에서는 `GatewayRoutesTest`가 라우트마다 어느 `gateway.upstream.*` 주소로 가는지, `GatewayApiTest` 등이 주소를 실행 인수로 받아 스텁으로 보내는지 지킵니다.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. ECS Service Connect

- 좋음: ECS 문서가 서비스끼리 잇는 방법으로 권하고(출처 19), 앱이 표준 DNS 이름 조회로 부르면 앱을 고치지 않아도 됩니다. 같은 AZ 우선 라우팅이 기본이지만 엔드포인트가 AZ 수의 2배 이상일 때만 동작해 이 배치(서비스당 2개)에서는 꺼집니다(출처 17).
- 나쁨: 위 「나쁜 점」. 프록시 TLS를 쓰려면 AWS Private CA가 필요하고 `awsvpc`에서만 됩니다(출처 18).

### B. 서비스별 내부 ALB

- 좋음: 호출하는 쪽이 어디든 같은 방식으로 부릅니다. ECS 문서는 인터넷에서 오는 연결에는 로드밸런서를 권하고, 서비스끼리는 로드밸런서 없는 방법(Service Connect 권장)을 안내합니다(출처 19).
- 나쁨: 서비스마다 로드밸런서를 만들고 관리합니다. 서비스가 늘면 같이 늘어납니다.

### C. Cloud Map DNS만

- 좋음: 태스크로 직접 가는 가장 짧은 경로이고 서비스마다 보안 그룹을 따로 줄 수 있습니다(출처 19).
- 나쁨: 재시도와 연결 실패 처리를 앱이 해야 하고, DNS 레코드가 캐시되는 동안 없어진 태스크로 갈 수 있습니다(출처 19). gateway는 `Retry` 필터가 없고 업스트림 하나만 알아 이 부담을 지기 어렵습니다.

### D. VPC Lattice

- 좋음: 대상 그룹에 태스크를 등록해 교차 클러스터·VPC·계정 연결, IAM 인증 정책, 경로·헤더 기반 라우팅을 얻습니다(출처 21).
- 나쁨: 지금은 단일 클러스터·VPC이고 인증은 서비스 토큰·JWT가 이미 맡아 쓸 이유가 약합니다 `[판단]`.

## 한계와 더 볼 것 (More Information)

- AWS에 올리지 않았고, 출처 14~21은 문서를 읽은 것이지 동작을 확인한 것이 아닙니다. 프록시 타임아웃·재시도·TLS와 Netty의 이름 해석(`http://order:8080`)은 올려서 확인할 항목입니다.
- 비용은 요금표를 열지 않아 B·D와 비교하지 않았습니다(A는 추가 요금이 없다고 문서가 적음, 출처 14).
- 코드 위치: gateway 설정 `services/gateway/app/src/main/resources/application.yml`(`gateway.upstream`), 로컬 데모 라우트 `DemoConfig`, 시험 환경 `GatewayEnv`·`E2eEnv`.
