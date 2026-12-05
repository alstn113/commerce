# 주문 알림과 거래 메일

웹 데모의 기본 채널은 인앱 알림과 거래 메일입니다. 주문 서비스가 커밋 뒤 릴레이를 깨우면 릴레이가 주문 사건을 Kafka로 보냅니다. 신호를 놓치거나 재시도가 필요하면 같은 릴레이가 폴링으로 처리합니다. 로그인한 회원은 알림 서비스가 사건을 읽어 인앱 알림을 저장한 뒤 목록에서 확인할 수 있습니다. 브라우저를 닫은 뒤에도 같은 안내를 보관할 수 있도록 가입 이메일로 거래 메일 한 통을 접수합니다. 기존 문자 업체는 회원 ID와 문구를 메모리에 기록했으며 실제 수신 주소를 사용하지 않았습니다.

| 웹 데모에서의 선택 | 수신에 필요한 정보 | 고객이 확인하는 곳 |
|---|---|---|
| 인앱 알림 | 인증된 회원 ID | 웹의 내 알림 목록 |
| 거래 메일 | 가입 이메일과 발신 도메인 | 메일함. 데모는 로컬 수신 기록 |
| 앱 푸시의 웹 대안인 FCM Web Push | 알림 권한, 브라우저별 등록 토큰, 서비스 워커, VAPID 키와 보안 컨텍스트 | 허용한 기기의 시스템 알림 |

현재 웹에는 기기 구독·해지 또는 토큰 갱신 기능이 없습니다. 메일은 가입 주소를 재사용하므로 푸시 권한 요청이 필요 없습니다. FCM은 비교 후보로 조사했습니다. [Firebase 웹 클라이언트 설정](https://firebase.google.com/docs/cloud-messaging/web/get-started)

## 수신 주소와 전송 계약

알림 워커가 회원 서비스의 `GET /internal/v1/users/{userId}/email`을 내부 서비스 토큰으로 호출합니다. 회원 서비스가 돌려주는 필드는 가입할 때 저장한 `email` 하나입니다. 현재 주소 변경 API와 가입 메일 소유권 확인 절차가 없으므로 주소 입력 오류나 타인 주소 등록까지 검증할 수 없습니다. 가입 주소는 주문 Kafka 사건, 인앱 알림 테이블, 실패 기록에 복사하지 않습니다. 회원 조회에 실패하면 제공자 호출도 건너뜁니다.

Amazon SES API v2의 `SendEmail`을 AWS SDK for Java 2.x로 호출합니다. 리전 엔드포인트의 `POST /v2/email/outbound-emails`로 SigV4 서명 요청을 보냅니다. 하나의 주문 알림에는 `FromEmailAddress`, 수신 주소 한 개를 담은 `Destination.ToAddresses`, 한글 제목과 본문을 담은 `Content.Simple.Subject`와 `Content.Simple.Body.Text`를 사용합니다. SES가 200과 `MessageId`를 주면 업체 접수가 끝납니다. 수신함 도착·반송 여부는 추적하지 않습니다. [SendEmail 요청·응답 및 오류](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_SendEmail.html)

운영에서는 `AWS_REGION`(기본 서울 `ap-northeast-2`), 해당 리전에서 인증한 발신 주소 `SES_FROM`, 회원 서비스의 `USER_BASE_URL`과 `INTERNAL_SERVICE_TOKEN`을 설정합니다. SDK가 기본 자격 증명 체인으로 요청을 서명하므로 ECS에서는 태스크 역할에 발신 자격 증명의 `ses:SendEmail` 권한을 부여할 수 있습니다. 신규 SES 계정은 리전별 샌드박스에서 검증된 수신자 또는 메일박스 시뮬레이터로만 보낼 수 있습니다. 실제 고객 주소로 발송하려면 해당 리전의 SES 콘솔에서 거래 메일 용도로 프로덕션 액세스를 신청합니다. [SDK 자격 증명 체인](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html) · [SES 프로덕션 액세스](https://docs.aws.amazon.com/ses/latest/dg/request-production-access.html)

로컬 데모와 E2E는 같은 SDK에 고정된 더미 키와 루프백 엔드포인트를 주입합니다. `python3 scripts/fake-ses.py`는 기본 18085번 포트에서 서명·요청 본문을 확인하고 메모리에 저장합니다. `GET /deliveries`는 모의 서버 전용이며 수신 주소, 내용과 접수 ID를 보여 줍니다. 같은 요청을 두 번 보내면 각각 새 ID로 접수합니다. 프로세스를 다시 실행하면 기록이 사라집니다.

## 재시도와 중복 발송 경계

주문 사건 ID로 inbox와 인앱 알림을 한 트랜잭션에 기록합니다. Kafka가 같은 사건을 다시 전달해도 알림 행은 하나입니다. SES의 `SendEmail`에는 발신자가 지정하는 멱등 토큰이 없습니다. 접수 뒤 응답이 유실된 상태에서 똑같은 요청을 보내면 메일 두 통이 접수될 수 있습니다. SDK 내부 자동 재시도를 끄고 워커가 결과에 따라 다음 동작을 결정합니다. [SendEmail 요청 필드](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_SendEmail.html)

| 워커에서 관찰한 결과 | 처리 |
|---|---|
| SES가 200과 메시지 ID를 반환 | 메시지 ID와 접수 완료 상태를 기록합니다. |
| SES가 429로 요청 거절 | 발송 기한 안에서 백오프 후 재시도합니다. 기본 최대 시도는 5회입니다. |
| 유효하지 않은 주소·발신자·권한 등 영구 거절 | 자동 발송을 중단하고 인앱 알림은 보존합니다. |
| 전송 후 타임아웃·5xx·메시지 ID 누락, 전송 중 워커 종료 | 접수 여부 확인이 필요한 상태로 남기고 자동으로 다시 보내지 않습니다. 전송 직전에 워커가 종료됐다면 메일이 한 통도 발송되지 않을 수 있습니다. |

기존 환경에서 전환할 때는 이전 알림 워커를 중지한 뒤 마이그레이션과 새 워커 기동을 진행합니다. 이미 완료된 알림은 그대로 보관하고, 새로 SES에 접수한 행에만 SES 메시지 ID를 기록합니다. 이전 워커가 전송 중이던 행은 임대가 만료되면 접수 여부 확인 대상으로 남습니다.

## 공개 한도와 증액 절차

SES 발송 한도는 AWS 계정·리전별로 적용되며 수신 주소 수를 기준으로 차감합니다. 운영 계정에 승인된 값과 증액 승인 여부는 실제 계정에서 확인해야 합니다.

| API | 기본 한도와 오류 | 실제 값 확인과 증액 |
|---|---|---|
| SES v2 `SendEmail` | 샌드박스는 수신자 기준 초당 1건, 최근 24시간 200건입니다. 프로덕션 한도는 사용 사례별로 다릅니다. 초당 속도 제한과 24시간 누적량 초과를 구분하며, SES가 거절한 요청은 자체 재발송하지 않습니다. API v2는 `TooManyRequestsException`(429), 발신 도메인 미검증·발송 정지 등은 400을 반환합니다. | AWS Service Quotas에서 발송 리전 → Amazon Simple Email Service → 보내기 할당량 또는 보내기 속도를 선택해 각각 증액을 요청합니다. AWS가 발송 품질·사용량에 따라 자동으로 늘릴 수도 있습니다. [공개 한도](https://docs.aws.amazon.com/ses/latest/dg/quotas.html) · [제한 초과 응답](https://docs.aws.amazon.com/ses/latest/dg/manage-sending-quotas-errors.html) · [증액 신청](https://docs.aws.amazon.com/ses/latest/dg/manage-sending-quotas-request-increase.html) |
| SES v2 `GetAccount` (운영자 조회) | 관리 API는 초당 1요청이며 이 호출 한도는 고정입니다. 워커는 메일마다 이를 호출하지 않습니다. | `aws sesv2 get-account --region ap-northeast-2`의 `SendQuota`에서 `Max24HourSend`, `MaxSendRate`, `SentLast24Hours`를 확인합니다. [GetAccount](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_GetAccount.html) · [관리 API 제한](https://docs.aws.amazon.com/ses/latest/dg/quotas.html) |
| FCM HTTP v1 `projects.messages.send` (비교 후보) | 기본 프로젝트당 분당 60만 메시지입니다. 요청 수와 단위가 다릅니다. | 초과 또는 과부하 시 429를 받습니다. 지수 백오프 및 `Retry-After`를 적용하고 만료된 등록 토큰은 정리합니다. | Google Cloud 콘솔의 Firebase Cloud Messaging API → Quotas & System Limits에서 실제 한도를 확인합니다. 매일 5분 연속 80% 이상 사용, 클라이언트 오류율 5% 미만 등 조건을 충족하면 분당 전송 행에서 최대 25% 증액을 신청할 수 있습니다. 출시는 별도로 Firebase Support에 미리 신청하며 승인은 보장되지 않습니다. [FCM 할당량](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas), [오류 코드](https://firebase.google.com/docs/cloud-messaging/error-codes) |
