# 주문 알림과 외부 발송

주문과 취소 이벤트를 Kafka에서 읽으면 알림 서비스는 인앱 알림과 발송 작업을 한 트랜잭션에 저장합니다. 데모와 E2E는 모의 알림톡에 연결합니다. 로컬·시험 프로필 외 환경에서는 기존 SES 어댑터를 사용합니다.

## 모의 알림톡 계약

`python3 scripts/fake-alimtalk.py --port 18085 --tps 200`으로 실행합니다. 주소는 `NOTIFICATION_ALIMTALK_BASE_URL`로 바꿀 수 있습니다. 고객 전화번호 대신 `demo-user-<회원 ID>`를 수신자로 쓰며, 모든 요청은 모의 서버의 메모리에만 남습니다.

| 요청 | 동작 |
|---|---|
| `POST /messages` | `recipient`, `templateCode`(`ORDER_NOTICE`), `text`를 받습니다. 주문 이벤트 ID를 `Idempotency-Key`로 보냅니다. 새 요청을 접수하면 202와 메시지 ID를 돌려줍니다. 같은 키와 본문은 기존 ID를 200으로 반환하고, 같은 키로 본문을 바꾸면 409로 거절합니다. |
| `GET /messages/{idempotencyKey}` | 접수 기록이 있으면 200과 메시지 ID, 없으면 404를 반환합니다. `GET /deliveries`는 데모의 접수 목록을 보여줍니다. |

모의 업체 한도는 모든 워커를 합쳐 최근 1초에 신규 접수 200건입니다. 한도를 넘으면 `429 Retry-After: 1`을 반환합니다. 같은 키로 이미 접수된 요청을 다시 확인하는 경우에는 신규 발송 슬롯을 쓰지 않습니다. 이 한도는 로컬 설정값이며 아래 처리량 계산에 쓰인 업체 계약은 가정입니다.

| 실패 | 워커 동작 |
|---|---|
| 429 | 업체가 알려 준 대기 시간과 자체 백오프 중 긴 값으로 다음 시도를 예약합니다. 모의 업체의 한도 거절은 회로 차단기의 장애 집계에서 제외합니다. |
| 400·409 등 명시적 거절 | 해당 발송 작업을 종료합니다. |
| 전송 타임아웃·5xx·접수 ID 누락 | 같은 키로 접수 결과를 한 번 조회합니다. 확인되면 `SENT`, 확인할 수 없으면 `UNKNOWN`으로 남깁니다. |
| 발송 중 워커 종료 | 임대가 만료되면 `UNKNOWN`으로 남깁니다. 이 경로에서는 자동 발송이나 결과 조회를 하지 않습니다. |

`SENT`는 업체 접수 상태입니다. 실제 단말 수신과 결과 콜백은 모의 계약에 포함하지 않았습니다. 모의 서버를 재시작하면 기존 결과와 멱등 기록이 사라집니다.

## SES 계약

알림 워커가 회원 서비스의 `GET /internal/v1/users/{userId}/email`을 내부 서비스 토큰으로 호출합니다. 회원 서비스가 돌려주는 필드는 가입할 때 저장한 `email` 하나입니다. 현재 주소 변경 API와 가입 메일 소유권 확인 절차가 없으므로 주소 입력 오류나 타인 주소 등록까지 검증할 수 없습니다. 가입 주소는 주문 Kafka 사건, 인앱 알림 테이블, 실패 기록에 복사하지 않습니다. 회원 조회에 실패하면 제공자 호출도 건너뜁니다.

Amazon SES API v2의 `SendEmail`을 AWS SDK for Java 2.x로 호출합니다. 리전 엔드포인트의 `POST /v2/email/outbound-emails`로 SigV4 서명 요청을 보냅니다. 하나의 주문 알림에는 `FromEmailAddress`, 수신 주소 한 개를 담은 `Destination.ToAddresses`, 한글 제목과 본문을 담은 `Content.Simple.Subject`와 `Content.Simple.Body.Text`를 사용합니다. SES가 200과 `MessageId`를 주면 업체 접수가 끝납니다. 수신함 도착·반송 여부는 추적하지 않습니다. [SendEmail 요청·응답 및 오류](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_SendEmail.html)

운영에서는 `AWS_REGION`(기본 서울 `ap-northeast-2`), 해당 리전에서 인증한 발신 주소 `SES_FROM`, 회원 서비스의 `USER_BASE_URL`과 `INTERNAL_SERVICE_TOKEN`을 설정합니다. SDK가 기본 자격 증명 체인으로 요청을 서명하므로 ECS에서는 태스크 역할에 발신 자격 증명의 `ses:SendEmail` 권한을 부여할 수 있습니다. 신규 SES 계정은 리전별 샌드박스에서 검증된 수신자 또는 메일박스 시뮬레이터로만 보낼 수 있습니다. 실제 고객 주소로 발송하려면 해당 리전의 SES 콘솔에서 거래 메일 용도로 프로덕션 액세스를 신청합니다. [SDK 자격 증명 체인](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html) · [SES 프로덕션 액세스](https://docs.aws.amazon.com/ses/latest/dg/request-production-access.html)

SES 요청 형식과 서명은 `SesMessageVendorClientTest`의 HTTP 대역으로 검증합니다.

## 재시도와 중복 발송 경계

주문 사건 ID로 inbox와 인앱 알림을 한 트랜잭션에 기록합니다. Kafka가 같은 사건을 다시 전달해도 알림 행은 하나입니다. SES의 `SendEmail`에는 발신자가 지정하는 멱등 토큰이 없습니다. 접수 뒤 응답이 유실된 상태에서 똑같은 요청을 보내면 메일 두 통이 접수될 수 있습니다. SDK 내부 자동 재시도를 끄고 워커가 결과에 따라 다음 동작을 결정합니다. [SendEmail 요청 필드](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_SendEmail.html)

| 워커에서 관찰한 결과 | 처리 |
|---|---|
| SES가 200과 메시지 ID를 반환 | 메시지 ID와 접수 완료 상태를 기록합니다. |
| SES가 429로 요청 거절 | 발송 기한 안에서 백오프 후 재시도합니다. 기본 최대 시도는 5회입니다. |
| 유효하지 않은 주소·발신자·권한 등 영구 거절 | 자동 발송을 중단하고 인앱 알림은 보존합니다. |
| 전송 후 타임아웃·5xx·메시지 ID 누락, 전송 중 워커 종료 | 접수 여부 확인이 필요한 상태로 남기고 자동으로 다시 보내지 않습니다. 전송 직전에 워커가 종료됐다면 메일이 한 통도 발송되지 않을 수 있습니다. |

## 여러 워커가 공유하는 발송 한도

`notification.send-rate-limit-per-second`의 기본값은 200입니다. 배포에서는 `NOTIFICATION_SEND_RATE_LIMIT_PER_SECOND`로 업체 계약에 맞춥니다. 같은 업체 계정에 연결된 워커는 Valkey 접속 정보와 이 설정값을 동일하게 맞춥니다. 기본 키는 `notification:provider:send-window`입니다. 모의 업체의 `--tps`는 별도로 지정합니다.

워커가 업체를 호출하기 전에 Valkey의 서버 시각으로 최근 1초의 허용 기록을 검사합니다. 오래된 허용 기록을 제거하고 새 허용을 기록하는 일은 Lua 한 번으로 실행합니다. 한도를 소진하면 가장 오래된 기록이 빠지는 시점 이후로 미룹니다. Valkey에 접근할 수 없으면 1초 이후로 미룹니다. 두 경우 모두 `SENDING`으로 바꾸거나 시도 횟수를 올리지 않습니다. 실제 재개 시점에는 워커의 폴링 간격도 영향을 줍니다. Valkey 키가 유실되면 이전 1초의 허용 기록도 사라지므로 업체의 429는 계속 처리합니다.

이 한도는 발송 작업의 최초 POST 호출을 제한합니다. 응답 유실 뒤 결과 조회는 업체에서 별도 한도를 적용할 수 있습니다.
