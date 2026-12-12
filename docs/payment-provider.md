# 토스페이먼츠 결제 계약

주문 서비스의 `PaymentGateway`는 주문 DB에 저장한 결제 시도와 외부 결제를 대조합니다. API와 worker는 같은 제공자를 사용합니다. 운영 프로필은 `https://api.tosspayments.com`에 서버용 `COMMERCE_TOSS_SECRET_KEY`로 접근합니다. `local`과 `test`는 루프백 HTTP 주소와 데모 전용 키를 사용합니다. 실행 중인 가짜 업체 하나를 두 주문 인스턴스가 공유하므로 다른 인스턴스에서 승인 결과를 조회하거나 취소할 수 있습니다.

## 인증과 서버 요청

브라우저 결제창에서 사용하는 공식 v2 SDK의 `requestPayment`에 주문 서비스의 결제 시도 ID를 `orderId`로 보내고 준비된 원화 금액을 전달합니다. SDK 인증 성공 시 리다이렉트의 `paymentKey`, `orderId`, `amount`를 주문 서버로 넘깁니다. 서버가 주문 소유자와 DB의 시도·금액을 확인하고 승인합니다. 웹 데모는 이 브라우저 인증 한 단계만 `/dev/toss/authenticate`로 대체합니다. 실제 결제창을 연결하려면 계약한 상점의 공개 클라이언트 키와 성공·실패 URL이 필요합니다. [결제 흐름](https://docs.tosspayments.com/guides/v2/get-started/payment-flow)

서버 요청은 `Authorization: Basic base64(시크릿키:)`를 사용합니다. 쓰기 요청에는 JSON 본문과 `Idempotency-Key`를 보냅니다. 시크릿 키는 브라우저와 로그에 남기지 않습니다. [인증과 멱등키](https://docs.tosspayments.com/reference/using-api/authorization)

| 요청 | 서버가 사용하는 계약 | 테스트 환경 요청 한도 | 라이브 요청 한도 |
|---|---|---|---|
| 승인 `POST /v1/payments/confirm` | `paymentKey`, `orderId`, `amount`. 응답의 결제 키·주문 번호·금액·잔액·상태를 확인합니다. | API당 100건/분 | 수치 미공개 |
| 결제 키 조회 `GET /v1/payments/{paymentKey}` | 웹훅과 승인 결과 불명 시 Payment를 다시 읽습니다. | API당 100건/분 | 수치 미공개 |
| 주문 번호 조회 `GET /v1/payments/orders/{orderId}` | 대사가 주문 시도별 Payment를 읽습니다. 두 조회 모두 404 중 `NOT_FOUND_PAYMENT`만 결제 없음으로 해석합니다. | API당 100건/분 | 수치 미공개 |
| 취소 `POST /v1/payments/{paymentKey}/cancel` | DB에 기록한 `cancelReason`과 `cancelAmount`로 전액·부분 취소를 요청합니다. | API당 100건/분 | 수치 미공개 |
| 거래 조회 `GET /v1/transactions` | 서울 시각의 `startDate`, `endDate`, `limit`를 보냅니다. 마지막 `transactionKey`를 `startingAfter`로 넘겨 다음 페이지를 읽습니다. | API당 100건/분, 최근 3일 | 과다 호출 시 429, 수치 미공개 |
| 정산 조회 `GET /v1/settlements` | `dateType=soldDate`, 매출일과 다음 날, 1부터 시작하는 `page`와 `size`로 읽습니다. 해당 일자의 `fees[].fee`를 더해 `payOutAmount`와 대조합니다. | API당 100건/분, 정산 내역 없음 | 과다 호출 시 429, 수치 미공개 |

토스페이먼츠는 테스트 환경의 API별 분당 한도를 명시합니다. 거래·정산의 한 페이지 최대 5,000건은 응답 레코드 수입니다. 거래는 당일, 정산은 다음 날부터 조회합니다. [테스트 환경의 요청 제한](https://docs.tosspayments.com/guides/v2/get-started/environment) · [코어 API 계약과 조회 조건](https://docs.tosspayments.com/reference)

라이브 상점별 TPS, 집계 단위(MID·키·IP), 순간 초과 허용량, 증액 자격·기한·승인 여부는 위 공식 문서에서 확인되지 않습니다. 특정 행사나 배치를 계획한다면 MID, 환경, 대상 API, 예상 평균·최대 요청률과 시간대를 적어 결제연동팀 `techsupport@tosspayments.com`에 현재 한도와 조정 가능 여부를 문의할 수 있습니다. 공개 셀프서비스 증액 절차는 확인되지 않았습니다. [공식 기술지원 창구](https://docs.tosspayments.com/guides/v2/get-started)

## 중복 결제와 오류 처리

- 승인과 취소를 전송하기 전에 DB에 의도를 남깁니다. 승인 멱등키는 시도 ID이고 취소 멱등키는 취소 의도별로 저장합니다. 제공자 멱등키의 유효기간은 최초 요청부터 15일입니다. 취소는 14일이 지난 의도를 사람 확인으로 넘깁니다. [멱등키 정책](https://docs.tosspayments.com/reference/using-api/authorization)
- 이행 기한 내에 명시적으로 카드가 거절되면 주문을 결제 대기로 되돌리고 사용 중인 쿠폰 예약을 해제합니다. 재시도는 원래 결제 시작 기한 안에만 가능합니다. 주문이 이미 이 기한을 넘겼다면 만료 배치가 재고를 반환합니다. 409 처리 중, 429, 5xx, 연결·응답 유실은 승인을 확정할 수 없어 대사 대상으로 남깁니다. HTTP 클라이언트는 즉시 재전송하지 않습니다. 이후 조회로 승인 전 상태나 결제 없음이 확인되고 주문 이행 기한이 남은 경우에만 같은 키로 다시 승인합니다. 기한이 지나면 주문을 닫고 PG 조회를 이어 갑니다. 서킷이 이미 열려 애초에 전송되지 않은 경우는 503으로 구분합니다. [주문 이행 기한](adr/0002-payment-result-unknown.md) · [API 오류 코드](https://docs.tosspayments.com/reference/error-codes) · [429의 의미](https://docs.tosspayments.com/reference/using-api/req-res) · [승인·취소 타임아웃](https://docs.tosspayments.com/resources/faq)
- 조회 404 중 `NOT_FOUND_PAYMENT`만 거래 없음으로 봅니다. 다른 조회 오류에서는 재전송하지 않습니다. 승인 404 중 `NOT_FOUND_PAYMENT_SESSION`은 세션 만료로 처리합니다. 승인 409는 거절로 처리하지 않습니다. `IDEMPOTENT_REQUEST_PROCESSING`은 보류하고, `ALREADY_PROCESSED_PAYMENT`(400 또는 409)는 즉시 한 번 조회해 식별자와 금액이 일치하는 미취소 전액 승인만 반영합니다. 이 조회가 차단돼도 이미 보낸 승인을 미전송으로 되돌리지 않습니다. 실제 상점의 승인 전 조회 응답과 오류별 캐시 여부는 검증하지 않았습니다.
- 연결 제한은 3초입니다. 결제 키·주문 번호 단건 조회는 읽기 5초와 별도 서킷 `tosspayments-lookup`을 사용합니다. 나머지 요청은 읽기 60초입니다. 이러한 설정만으로 전체 경과 시간의 상한을 보장하지는 않습니다. 거래·정산 조회 오류는 조회 실패로 전달해 빈 장부와 구별합니다. 대사 시간 구간은 애플리케이션에서 시작 포함·끝 제외로 한 번 더 거릅니다. [타임아웃 안내](https://docs.tosspayments.com/resources/glossary/timeout)
- 취소 응답의 결제 키와 주문 번호를 확인하고 `lastTransactionKey`로 이번 응답의 취소 명세를 찾습니다. 취소 상태가 `DONE`이고 금액·사유·잔액이 일치할 때 주문 수량을 취소 처리합니다. 동일 멱등키의 성공 응답은 재사용할 수 있습니다. 사용자 취소에서 `ALREADY_CANCELED_PAYMENT` 오류만 받거나 성공 명세가 어긋나면 `CANCEL_NEEDS_REVIEW`로 사람에게 넘깁니다. 보류 주문의 잔여 금액 전체를 취소할 때는 PG를 별도로 조회해 결제 키, 승인 총액, 전액 환불 및 잔액 0원이 확인되면 주문을 닫습니다. 일반 카드 결제의 `cancelRequestId`는 null이어서 이후의 단순 조회만으로 같은 금액·사유의 어느 취소가 이번 요청이었는지 특정하기 어렵습니다. 거래 목록은 `DONE`만 승인, `CANCELED`와 `PARTIAL_CANCELED`만 취소로 분류합니다. 다른 상태는 상세 조회 대상에 포함합니다. [결제 취소와 거래 객체](https://docs.tosspayments.com/reference)
- 주문 만료 뒤에 발견한 승인은 주문 취소와 별도로 처리합니다. PG 취소 작업을 저장한 뒤 전송하고, 응답을 잃으면 PG 결제 상태와 잔액을 조회합니다. 같은 결제 키와 승인 총액에서 전액 취소와 잔액 0원을 확인하면 작업을 닫습니다. 주문 상태와 반환한 재고는 유지합니다. 서비스는 주문 만료 사건을 발행하며, 늦은 PG 취소 완료만을 위한 별도 고객 알림 사건은 없습니다. [종료된 주문의 결제 취소](adr/0002-payment-result-unknown.md#종료된-주문의-쿠폰-해제와-결제-취소)
- PG의 `requestedAt`은 결제 요청 시각입니다. 인증 완료 시각은 주문 서버가 받지 않으며 서버의 승인 시작 시각도 인증보다 늦을 수 있습니다. 복구 작업은 인증보다 앞선 결제 시도 생성 시각부터 10분 미만일 때만 재전송합니다. 이 시각이 지나도 PG가 반환한 최종 승인·거절·만료를 계속 확인합니다. [Payment 객체](https://docs.tosspayments.com/reference)
- 가짜 인증 뒤 승인 유효기간 600초는 구매자가 인증을 마친 시점부터 계산합니다. 공식 웹훅 안내는 결제창을 연 뒤 인증까지 30분, 인증 뒤 승인 호출까지 10분으로 구분합니다. [결제 상태 변경 웹훅](https://docs.tosspayments.com/reference/using-api/webhook-events)
- 토스페이먼츠는 구매자에게 승인·취소 안내 메일을 보낼 수 있습니다. 데모 주문 알림과 제공자의 결제 안내는 서로 다른 발신자가 보내므로 한쪽의 멱등키로 다른 쪽 발송을 제어할 수 없습니다. [결제 결과 안내](https://docs.tosspayments.com/guides/v2/learn/payment-results)

## 로컬 계약 검증

`python3 scripts/fake-toss.py --port 19091`로 가짜 업체를 시작합니다. 자동 시험에서는 `--port 0`이 선택한 포트를 첫 줄에 출력합니다. 주문 프로세스들은 같은 `COMMERCE_TOSS_BASE_URL=http://127.0.0.1:<포트>`를 사용합니다. 로컬 데모와 E2E는 승인·조회·부분 취소를 HTTP로 수행하고, 주문 서비스 단위의 장애 시나리오 시험은 테스트 전용 인메모리 제공자로 시간을 제어합니다.

가짜 업체는 프로세스 메모리에 승인·취소·멱등 응답을 보관합니다. 재기동하면 가짜 장부가 초기화되므로 데모 중에는 같은 프로세스를 유지해 주세요. `RATE_LIMIT`은 승인 429, `TIMEOUT_AFTER_APPROVE`는 승인 기록 뒤 504를 반환합니다. 실 카드사 인증, 실제 정산 주기와 수수료, 가맹점별 한도는 검증 범위 밖입니다. 가짜 정산의 다음 날 2% 수수료는 시험값입니다.
