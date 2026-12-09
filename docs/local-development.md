# 로컬 데모와 테스트

JDK 25, Python 3, Docker Compose, curl을 준비하고 저장소 루트에서 실행합니다.

```bash
python3 scripts/demo.py start
```

기존 데이터를 이어서 씁니다. 처음부터 실습하려면 `python3 scripts/demo.py start --fresh`로 이 체크아웃의 데모 볼륨을 초기화하고 시드를 다시 넣습니다. 포트가 이미 사용 중이면 해당 번호를 알려주고 시작을 멈춥니다.

서비스별 Flyway 스키마를 V1으로 통합했습니다. 현재 쿠폰 V1에는 `first_come_issue_results`가 들어갑니다. 이전 V1 또는 통합 전 마이그레이션을 이미 적용한 데모 DB는 Flyway 검증을 통과하지 못하므로 새 데모 DB가 필요합니다. `--fresh`는 데모 데이터를 지우므로, 남겨야 할 데이터는 먼저 별도로 보관합니다.

시드가 끝나면 [로컬 쇼핑몰](http://localhost:8000/demo/)에서 **둘러보기**를 눌러 구매·취소, 쿠폰 발급을 확인합니다.

```bash
python3 scripts/demo.py check  # 데모 화면과 시드 상품 조회
python3 scripts/demo.py stop   # 서비스와 인프라 종료, 컨테이너 볼륨 보존
```

서비스 로그는 `build/demo/`에 있습니다. 실행 옵션은 `python3 scripts/demo.py --help`에서 볼 수 있습니다. 로컬 데모·통합 테스트·부하 시험은 [같은 이미지 목록](../tests/images.properties)의 패치 태그를 사용합니다.

## 자동 테스트

데모 실행 없이 [구매·쿠폰 E2E 시험](../tests/system/src/test/kotlin/com/commerce/e2e/CouponPaymentEndToEndTest.kt)을 바로 돌릴 수 있습니다. 시험 인프라는 Testcontainers가 준비합니다.

```bash
./gradlew :tests:system:e2eTest --tests '*CouponPaymentEndToEndTest'
```

[전체 검사](../AGENTS.md#명령어) · [부하 시험](../tests/load/README.md)
