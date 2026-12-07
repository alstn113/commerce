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

기존 환경에서 전환할 때는 이전 알림 워커를 중지한 뒤 마이그레이션과 새 워커 기동을 진행합니다. 이미 완료된 알림은 그대로 보관하고, 새로 SES에 접수한 행에만 SES 메시지 ID를 기록합니다. 이전 워커가 전송 중이던 행은 임대가 만료되면 접수 여부 확인 대상으로 남습니다.

## 공개 한도와 증액 절차

SES 발송 한도는 AWS 계정·리전별로 적용되며 수신 주소 수를 기준으로 차감합니다. 운영 계정에 승인된 값과 증액 승인 여부는 실제 계정에서 확인해야 합니다.

| API | 기본 한도와 오류 | 실제 값 확인과 증액 |
|---|---|---|
| SES v2 `SendEmail` | 샌드박스는 수신자 기준 초당 1건, 최근 24시간 200건입니다. 프로덕션 한도는 사용 사례별로 다릅니다. 초당 속도 제한과 24시간 누적량 초과를 구분하며, SES가 거절한 요청은 자체 재발송하지 않습니다. API v2는 `TooManyRequestsException`(429), 발신 도메인 미검증·발송 정지 등은 400을 반환합니다. | AWS Service Quotas에서 발송 리전 → Amazon Simple Email Service → 보내기 할당량 또는 보내기 속도를 선택해 각각 증액을 요청합니다. AWS가 발송 품질·사용량에 따라 자동으로 늘릴 수도 있습니다. [공개 한도](https://docs.aws.amazon.com/ses/latest/dg/quotas.html) · [제한 초과 응답](https://docs.aws.amazon.com/ses/latest/dg/manage-sending-quotas-errors.html) · [증액 신청](https://docs.aws.amazon.com/ses/latest/dg/manage-sending-quotas-request-increase.html) |
| SES v2 `GetAccount` (운영자 조회) | 관리 API는 초당 1요청이며 이 호출 한도는 고정입니다. 워커는 메일마다 이를 호출하지 않습니다. | `aws sesv2 get-account --region ap-northeast-2`의 `SendQuota`에서 `Max24HourSend`, `MaxSendRate`, `SentLast24Hours`를 확인합니다. [GetAccount](https://docs.aws.amazon.com/ses/latest/APIReference-V2/API_GetAccount.html) · [관리 API 제한](https://docs.aws.amazon.com/ses/latest/dg/quotas.html) |
| FCM HTTP v1 `projects.messages.send` (비교 후보) | 기본 프로젝트당 분당 60만 메시지입니다. 요청 수와 단위가 다릅니다. 초과 또는 과부하 시 429를 받습니다. 지수 백오프 및 `Retry-After`를 적용하고 만료된 등록 토큰은 정리합니다. | Google Cloud 콘솔의 Firebase Cloud Messaging API → Quotas & System Limits에서 실제 한도를 확인합니다. 매일 5분 연속 80% 이상 사용, 클라이언트 오류율 5% 미만 등 조건을 충족하면 분당 전송 행에서 최대 25% 증액을 신청할 수 있습니다. 출시는 별도로 Firebase Support에 미리 신청하며 승인은 보장되지 않습니다. [FCM 할당량](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas), [오류 코드](https://firebase.google.com/docs/cloud-messaging/error-codes) |

## 알림톡 후보 비교

2026-12-07 공개 문서 기준입니다. NHN Cloud의 KakaoTalk Bizmessage 알림톡 v2.3 일반 발송과 인포뱅크 비즈고의 통합 알림톡 API를 비교합니다. 실제 운영 계정과 발송으로는 검증하지 않았습니다.

| 항목 | NHN Cloud KakaoTalk Bizmessage | 인포뱅크 비즈고 |
|---|---|---|
| 발송 한도 | 일반 발송 요청당 최대 **1,000명**입니다. 발신 프로필별 일일 한도는 `dailyMaxCount`로 확인합니다. 릴리스 노트가 안내한 대상 프로필의 기본값은 **1,000건/일**입니다. v2.3 공개 가이드에서 초당 호출 한도와 적용 단위는 확인되지 않았습니다. 별도 상품인 Notification Hub에는 300 RPS가 문서화돼 있습니다. [발송 API](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/alimtalk-api-guide/) · [일일 한도 안내](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/release-notes/) · [발신 프로필](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/sender-api-guide-v2.0/) · [Notification Hub 한도](https://docs.nhncloud.com/ko/Notification/Notification%20Hub/ko/api-guide-v1x0/common-info/) | 공개 기본값은 **발송 API 200 TPS**, 관리·조회·리포트 등 **비발송 API 5 TPS**입니다. 알림톡 요청당 최대 **200명**입니다. 계정별 실제 한도와 한도를 공유하는 범위는 계약과 연동 설정에서 확인합니다. [공통 한도](https://developers.bizgo.io/api-sdk/api-reference) · [알림톡 API](https://developers.bizgo.io/en/api-sdk/api-reference/comm/kakao-alimtalk) · [연동 설정](https://developers.bizgo.io/guide/setup) |
| 멱등키 | `X-NC-API-IDEMPOTENCY-KEY` 헤더를 씁니다. 같은 키가 **10분 안에** 다시 오면 중복 오류 `-1005`로 거절합니다. 중복 오류에서 최초 `requestId`를 되돌려준다는 계약은 확인되지 않았습니다. [발송 API](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/alimtalk-api-guide/) · [오류 코드](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/error-code/) | 본문의 `idempotencyKey`와 `idempotencyTtl`을 함께 씁니다. 이미 접수된 수신자는 SDK에서 `duplicates`(`A301`)로 구분합니다. 릴리스 노트는 TTL을 **1~86,400초**, SDK 문서는 **0~86,400초**로 안내합니다. SDK는 키가 있고 TTL을 생략하면 86,400초를 채웁니다. 양의 TTL을 명시하고, 중복 응답에서 최초 `msgKey`가 복원되는지는 연동 시험으로 확인합니다. [SDK 발송](https://developers.bizgo.io/en/api-sdk/sdk/send) · [릴리스 노트](https://developers.bizgo.io/en/updates/25-11/25.11.30-11-api) |
| 결과 조회 | 단건은 `requestId + recipientSeq`로 조회합니다. 응답을 잃어도 요청/등록 시간 범위와 `recipientGroupingKey`로 목록을 좁힐 수 있습니다. 발송 결과 웹훅에도 그룹 키가 옵니다. 요청에 내부 발송 ID를 그룹 키로 남겨 결과를 연결합니다. [목록·단건 조회](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/alimtalk-api-guide/) · [결과 웹훅](https://docs.nhncloud.com/ko/Notification/KakaoTalk%20Bizmessage/ko/webhook-api-guide/) | 단건은 업체가 준 `msgKey`로 최근 **30일** 리포트를 조회합니다. API 키 설정에 따라 웹훅 또는 폴링을 사용합니다. 폴링은 한 번에 최대 **1,000건**이며 처리 후 `reportId`로 수신 확인을 보냅니다. 미처리 리포트는 **3일** 보존합니다. 최초 응답을 잃어도 수신자별 `ref`로 도착한 리포트와 내부 작업을 연결할 수 있습니다. 단건 조회에는 `msgKey`가 필요합니다. [리포트 API](https://developers.bizgo.io/api-sdk/api-reference/comm/report) · [폴링 제약](https://developers.bizgo.io/en/guide/report/polling) · [수신 모드](https://developers.bizgo.io/guide/setup) |

업체 접수와 최종 발송 결과는 별도 상태로 관리합니다. 첫 호출 전에 내부 발송 ID와 멱등키를 저장하고, 응답 유실 시에는 처음과 같은 요청을 멱등 보장 시간 안에서만 재시도하는 방안을 검증합니다. 중복 응답을 받거나 조회 결과가 아직 비어 있으면 최종 발송 여부를 확정하지 않습니다. 키가 만료됐고 접수를 확인할 수 없으면 자동으로 새 키를 만들어 다시 보내지 않습니다. 도입 전 시험에는 최초 응답 유실, 여러 수신자 중 일부만 접수된 요청, 그룹 키 또는 `ref`로 리포트를 연결하는 경우를 포함합니다.

### Redis 토큰 버킷 도입 기준

**현재는 보류합니다.** 알림톡 계정의 계약 한도와 워커의 실제 발송량이 정해지지 않았습니다. MySQL의 `FOR UPDATE SKIP LOCKED`와 작업 임대는 워커에 서로 다른 일을 배정합니다. 한 워커는 순차 발송하지만, 배치가 가득 차면 다음 배치를 즉시 가져가므로 전체 호출 속도의 상한은 없습니다.

1. **같은 단위로 비교합니다.** 업체 한도가 API 요청 수에 적용되는지 수신자 수에 적용되는지 확인합니다. 발송 시도/초, 수신자/초, 제한 응답 비율, 가장 오래 기다린 작업의 나이, 리포트 적체를 봅니다. 비즈고의 비발송 한도와 NHN Cloud의 일일 한도는 별도로 관리합니다.
2. **여러 워커가 공유 한도를 넘길 수 있으면 공용 제한기를 둡니다.** 짧은 몰림을 허용하는 계약에는 Redis 토큰 버킷을 고려합니다. 업체의 한도 공유 범위에 맞게 키를 정하고, 수신자 기준 한도라면 배치 인원만큼 차감합니다. 일정 간격이 필요한 계약에는 발송 속도를 고르게 제한하는 방식을 택합니다. [Redis 분산 속도 제한](https://redis.io/docs/latest/develop/use-cases/rate-limiter/)
3. **토큰이 없으면 발송 시작을 기록하기 전에 다음 시각으로 미룹니다.** 발송 시도 횟수를 올리지 않고 DB 트랜잭션이나 워커를 잡아 둔 채 기다리지 않습니다. 업체의 명시적 한도 거절에는 백오프를 적용하고, 응답 유실은 위 멱등키와 리포트 계약으로 판단합니다.

Resilience4j의 `RateLimiter`는 JVM별 실행 횟수를 주기마다 초기화합니다. 세 워커에 각각 200건/초를 주면 합계가 600건/초까지 올라갈 수 있습니다. 게이트웨이의 Redis 리미터는 인바운드 경로에 적용되므로 워커의 외부 발송에는 적용되지 않습니다. 공유 제한기가 필요해지면 Bucket4j의 Redis·Valkey 백엔드와 `refillGreedy`를 사용할 수 있습니다. 업체가 최근 1초에 정확히 200건만 허용한다면 토큰 버킷의 순간 버스트와는 한도 의미가 다르므로, 작은 버스트나 일정 간격 전송을 검토합니다. [Resilience4j RateLimiter](https://resilience4j.readme.io/docs/ratelimiter) · [Bucket4j](https://bucket4j.com/8.18.0/toc.html)

### 행사 때 대기량을 가늠하는 예

기존 [주문 트래픽 가정](traffic-assumptions.md)의 일평균 주문 30만 건과 별도로, 행사 중 외부 채널 작업이 60초 동안 초당 300건 들어온다고 둡니다. 한 작업에 API 호출 한 번, 가상의 계약 한도 초당 200회, 내부 상한과 실제 처리 속도 초당 180건을 가정하면 행사 끝에 약 7,200건이 남습니다. 이후에도 초당 10건이 들어오면 소진에 약 42초가 더 듭니다. 처음 적체와 재시도를 0으로 둔 계산이며 실측 또는 업체 계약값이 아닙니다.

현재 워커는 최대 50건에 30초 임대를 잡고 순차 처리합니다. 업체 호출이 느린 시나리오에서는 신규 작업의 첫 발송 대기 시간과, 첫 호출 전에 임대가 끝난 작업을 따로 확인합니다. 그런 경우가 누적된다면 한 번에 선점하는 수와 회수 작업에 배정하는 몫부터 조정할 수 있습니다. 호출 속도와 동시에 진행되는 호출 수, 최종 발송 리포트 적체도 각각 확인합니다. 일일 한도 소진은 초당 제한과 복구 시점이 다르므로, 재개 가능 시각이 발송 기한을 넘는 건에 짧은 백오프를 반복하지 않습니다.
