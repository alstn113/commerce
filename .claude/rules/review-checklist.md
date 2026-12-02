---
paths:
  - "**/core/src/**"
---

새 모델·유스케이스·인터페이스를 만들거나 변경을 리뷰할 때 아래를 봅니다. 도구가 잡는 위반은 검사 실패로 드러납니다. 나머지는 각 행의 검사 방법에 따라 리뷰에서 확인합니다.

# 설계 리뷰 체크리스트

| 규칙 | 검사 방법 |
|---|---|
| HTTP·메시지의 모양(경로·상태·본문·오류 코드·토픽)을 바꿨다면 `docs/contracts/`의 계약을 먼저 고쳤는지, 계약과 코드가 같은지 봅니다. | `RouteContractTest`·API 시험의 `ApiContract`·`AsyncApiParityTest`, 계약 자체의 옳고 그름은 리뷰 |
| 새 계층·인터페이스가 맡는 책임과 기존 경계로 처리할 수 있는지를 [책임과 확장점](architecture.md#책임과-확장점)에 맞춰 확인합니다. | 리뷰 |
| Repository 인터페이스는 한 업무 개념(애그리거트) 단위로 둡니다. 메서드가 계속 늘면 인터페이스를 나누는 것을 먼저 검토합니다. | 리뷰 |
| 생성자·팩토리의 `init`·`require`에서 잘못된 값을 막아 객체 생성을 차단합니다. | 리뷰 |
| 새 도메인 개념(금액·수량·식별자)은 `@JvmInline value class`를 먼저 검토합니다. | 리뷰 |
| 서비스가 모델의 값을 꺼내 규칙을 계산하는 대신 모델에 맡깁니다(Tell, don't ask). | 리뷰 |
| 도메인 이벤트는 일어난 일을 과거형(`OrderEvent.Paid`·`OrderEvent.Expired`)으로, 명령은 동사 원형으로 시작하게(`IssueFirstComeCommand`) 짓습니다. | 리뷰(접미사 배치는 [배치표](dto.md)) |
| 같은 업무 개념의 용어가 계층별로 일치하고, 타입과 함수 이름으로 대상·동작을 알 수 있는지 [코드 작성 규칙](code-style.md)에 맞춰 확인합니다. | 리뷰 |
| Boolean 인자는 호출할 때 이름을 붙입니다(`done = true`). | 리뷰 |
| `object`는 sealed 하위의 `data object`와 상태 없는 도메인 규칙에만 쓰고, 숨은 전역 상태를 만들지 않습니다. | 리뷰 |
| 계층 의존 방향·서비스 경계·domain과 application의 프레임워크 무지는 도구가 막지만 서비스 모듈의 클래스만 읽습니다. 새 모듈·gateway를 건드리면 검사 대상에 들어갔는지 봅니다. | `ArchitectureTest`(서비스 경계·계층 방향·domain·application이 쓸 수 있는 패키지), 검사 대상 범위는 리뷰 |
| Service 하나가 유스케이스 하나이고 진입점이 `invoke` 하나인지, Service가 Service를 주입받지 않는지는 `ArchitectureTest`가 바이트코드로 찾습니다. `operator` 여부, 유스케이스가 둘 이상 섞였는지는 리뷰에서 봅니다. | `ArchitectureTest`(유스케이스), 나머지는 리뷰 |
