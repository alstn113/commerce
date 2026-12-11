# 선착순 쿠폰의 세 가지 발급 경로 비교

## 실행

Docker와 Go 1.24 이상을 준비한다. 같은 호스트와 기반 리비전에서 세 경로를 각각 세 번 실행한다. 실행 순서는 동기 → 비동기 단건 → 비동기 배치, 단건 → 배치 → 동기, 배치 → 동기 → 단건이다. 각 회차는 새 앱, MySQL, Valkey, Kafka 컨테이너와 새 행사에서 시작한다.

```sh
bash tests/load/checks/first-come-three-way-run.sh coupon-three-way-local
python3 tests/load/checks/first-come-three-way-summary.py tests/load/out/coupon-three-way-local
```

각 방식으로 준비 요청 20건을 발급한 뒤 본 행사에 고객마다 한 번씩 요청한다. 발급 한도 7,300장과 초당 900건, 8초를 고정한다. 앱 컨테이너는 CPU 4개와 RAM 3GiB, DB는 CPU 1.5개와 RAM 1.5GiB, Kafka는 CPU 1개와 RAM 1GiB, Valkey는 CPU 0.5개와 RAM 256MiB를 쓴다. 부하 생성기는 CPU 2개와 RAM 768MiB를 따로 쓰며 이전 응답을 기다리지 않고 다음 요청을 보낸다.

동기 경로는 테스트 전용 HTTP 엔드포인트에서 단건 발급 서비스를 직접 호출한다. 비동기 단건은 같은 발급 서비스를 Kafka 소비자가 호출하고, 비동기 배치는 소비자가 같은 행사 요청을 최대 50건씩 처리한다. 세 경로는 실험 브랜치의 같은 빌드에서 비교한다.

## 측정 기준

- 성공 응답 지연은 동기 발급의 200과 비동기 접수의 202에서 각각 계산한다. 미응답과 다른 상태는 별도 건수로 센다.
- 실제 발급의 관측 시간은 각 요청을 보낸 시점부터 해당 고객의 쿠폰 행이 MySQL에 처음 보인 시점까지 잰다. 별도 DB 연결로 약 100ms 간격으로 조회하므로 정확한 커밋 시각보다 늦을 수 있다. 브라우저 폴링은 포함하지 않는다.
- 관측한 DB 발급 건수 외에도 최종 쿠폰 행, 사용자별 발급 결과, 카운터, 발급된 고유 사용자 수를 서로 대조한다. 요약 파일에는 부하 생성기의 전송 지연과 성공 응답이 없어도 DB에 발급된 건수를 남긴다.

## 배치 워커와 접수의 동시 실행 비교

배치 방식만 사용하고, 접수 부하 동안 발급 리스너가 동작하는 조건과 일시 정지한 조건을 각 두 회차씩 교대로 실행한다. 정지 회차는 모든 응답을 받은 시점에 발급이 0건인지 확인하고 리스너를 다시 시작한다.

```sh
bash tests/load/checks/first-come-three-way-run.sh coupon-overlap-local worker-overlap
python3 tests/load/checks/first-come-three-way-summary.py tests/load/out/coupon-overlap-local --worker-overlap
```
