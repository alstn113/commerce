# SKU별 재고 잠금의 영향 범위를 검증

보고서 01편의 재현 기록입니다. 실행일은 2026-12-11(KST), 기준 커밋은 `7b6cd7b2`입니다.

## 재현 조건

MySQL에서 특정 SKU를 `SELECT … FOR UPDATE`로 잠근 상태로 두 고객의 주문을 동시에 시작합니다. 데이터가 서로 다른 상품에 속하는 경우와 같은 상품의 서로 다른 색상 옵션인 경우를 각각 실행합니다.

## 실행

JDK 25와 Docker를 준비한 뒤 이 브랜치의 저장소 루트에서 실행합니다.

```sh
./gradlew --no-daemon --build-cache --max-workers=1 \
  :services:order:boot:integrationTest --tests '*SkuAdminRaceIT' --tests '*CheckoutOrderApiTest'
```

Gradle 결과 XML은 각 모듈의 `build/test-results/<작업 이름>/`에 생성됩니다.

## 결과

잠긴 SKU의 주문만 대기합니다. 다른 SKU의 주문은 잠금이 풀리기 전에 `PENDING`에 도달하고, 잠금을 푼 뒤 두 SKU의 재고가 각각 한 개씩 줄어듭니다. 주문서 검증은 결제하기 전에 현재 단가와 수량을 다시 확인하는 경계도 다룹니다.

- `SkuAdminRaceIT` 11건 통과.
- `CheckoutOrderApiTest` 12건 통과.

## 범위

주문 두 건의 잠금 영향 범위를 확인합니다. 단일 SKU에 트래픽이 몰릴 때의 처리량이나 자원 한도는 측정하지 않습니다.

## 추가 검증 코드

- [SkuAdminRaceIT.kt](../../services/order/boot/src/integrationTest/kotlin/com/commerce/order/ordering/application/SkuAdminRaceIT.kt)
