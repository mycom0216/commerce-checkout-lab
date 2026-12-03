# 요구사항 명세서

## 1. 기능 및 인수 조건

| ID | 요구사항 | 인수 조건 |
|---|---|---|
| FR-01 | 상품 목록 조회 | `GET /api/products` → `200`, 데모 상품 배열 반환 |
| FR-02 | 주문 생성 및 금액 계산 | `POST /api/orders` → `201`. 저장된 상품 가격 × 수량 합으로 금액 계산. 주문 조회 URL을 `Location` 헤더로 제공. 주문 ID, `PENDING`, 품목 스냅샷 반환 |
| FR-03 | 주문 조회 | `GET /api/orders/{id}` → `200`. 없는 ID는 `404` |
| FR-04 | 결제 입력 검증 | `POST /api/orders/{id}/payments` 호출 시 키와 유효한 바디가 필요. 신규 시도에서 저장된 주문 총액과 다르면 `400` |
| FR-05 | 멱등 재시도 | 기존 주문·키로 동일한 `amount`와 `outcome`을 보내면 기존 결제 ID·결과 반환. 같은 키에 입력이 다르면 `409` |
| FR-06 | 승인과 거절 | `APPROVE` → 결제 `APPROVED`, 주문 `PAID`. `DECLINE` → 결제 `DECLINED`, 주문 `PENDING`. 둘 다 HTTP `200` |
| FR-07 | 재승인 방지 | 이미 결제된 주문에 새 키를 쓰면 `409`. 거절된 주문에는 새로운 키로 재시도 가능 |
| NFR-01 | 원자성과 동시성 | 동일 주문에 대한 갱신을 DB 행 잠금으로 순서화. 성공하지 못한 처리는 부분 저장하지 않음 |
| NFR-02 | 저장 지속성 | 일반 실행의 파일 기반 DB에서 서버를 재시작해도 생성된 주문·결제 조회 가능 |
| NFR-03 | 실거래 방지 | 외부 결제사 호출·결제수단 입력·개인정보 저장을 구현하지 않음 |

## 2. API 계약

기본 미디어 유형은 JSON입니다. `{id}`는 주문 UUID이며 금액은 원화 정수입니다. 상품 목록과 주문 품목은 상품 ID 오름차순으로 반환합니다.

| 요청 | 입력 | 성공 응답 |
|---|---|---|
| `GET /actuator/health` | 없음 | `200`: 실행 상태가 정상일 때 `{"status":"UP"}` |
| `GET /api/products` | 없음 | `200`: `[{id,name,price}]` |
| `POST /api/orders` | `{"items":[{"productId":"P100","quantity":2}]}` | `201`: 주문 객체 |
| `GET /api/orders/{id}` | 경로의 주문 UUID | `200`: 주문 객체 |
| `POST /api/orders/{id}/payments` | `Idempotency-Key` 헤더. 예: `{"amount":24000,"outcome":"APPROVE"}` | `200`: 결제 객체. P100 두 개 주문의 예시이며, 실제 주문의 `totalAmount` 사용 |

- **입력 경계:** 품목 1~20개, 각 수량 1~100개, 동일 상품 중복 행 불가. 상품 ID는 영문·숫자·점·밑줄·하이픈 1~32자, 멱등 키는 동일 문자 집합으로 1~80자. 허용 결제 금액·주문 총액은 1~1,000,000,000원. JSON 소수값은 정수 항목에서 허용하지 않습니다.
- **주문:** `{id,status,totalAmount,items:[{productId,productName,quantity,unitPrice,lineTotal}]}`
- **결제:** `{id,orderId,status,amount,orderStatus}`
- **멱등 키 범위:** 주문 ID와 함께 식별합니다. 요청 금액·모의 결과가 같은 경우에만 재사용합니다. 이때 결제 응답의 `orderStatus`는 그 시도의 결과를 나타내며, 현재 상태는 주문 조회 API를 사용합니다.

오류 응답 예시: `{"code":"AMOUNT_MISMATCH","message":"Payment amount does not match the order."}`

| 상태 및 오류 코드 | 의미 | 호출자의 대응 |
|---|---|---|
| `400`: `INVALID_REQUEST`, `AMOUNT_MISMATCH` | 유효하지 않은 본문/경로/필수 헤더 또는 금액 불일치 | 입력과 주문 총액 확인 후 재시도 |
| `404`: `ORDER_NOT_FOUND`, `PRODUCT_NOT_FOUND` | 대상 주문 또는 상품이 없음 | 올바른 ID를 조회한 뒤 요청 |
| `409`: `IDEMPOTENCY_CONFLICT`, `ORDER_ALREADY_PAID` | 같은 키에 다른 입력, 또는 결제된 주문에 새 키 | 이전 결제 결과 또는 현재 주문 상태 확인 |
| `200 + DECLINED` | 모의 서비스가 결제를 정상적으로 거절 | 거절 이력과 별도로 새 키를 사용해 새 시도 |

## 3. 검증 추적표

[HTTP 통합 테스트](../src/test/java/com/mycom0216/checkout/CheckoutHttpTest.java)는 실제 로컬 HTTP 서버와 테스트용 H2에서 동작합니다. 아래 표는 기대 동작 및 연결된 검증을 보여 주며, 실행 결과는 README와 CI를 참고합니다.

| 검증 ID | 검증 방법 및 기대 결과 | 코드 | 요구사항 |
|---|---|---|---|
| QA-01 | 상품 확인 → 두 개 수량으로 주문 → 저장된 단가와 총액 및 조회 응답 확인 | `orderAndApprovedPayment` | FR-01 ~ FR-03 |
| QA-01A | 상품 변경 후 주문 당시 이름과 단가 및 결제 금액을 유지 | `orderKeepsCatalogSnapshotAfterProductPriceChanges` | FR-02, FR-03 |
| QA-02 | 주문 금액과 다른 결제, 없는 주문/상품, 필수 헤더 누락 → `400` 또는 `404` | `rejectsInvalidOrdersAndPaymentInputs` | FR-02 ~ FR-04 |
| QA-03 | 정상 승인 후 같은 키·본문으로 재전송 → 동일 ID. 수정한 입력 또는 새 키 → `409` | `replaysSamePayloadAndRejectsAChangedOrAdditionalRequest` | FR-05, FR-07 |
| QA-04 | 거절 후 같은 키 재생 → 기존 `DECLINED`. 새 키로 승인 후 조회 → `PAID` | `retriesDeclineWithNewKeyAndReplaysOriginalBusinessState` | FR-05, FR-06 |
| QA-05 | 동일 주문에 동시 요청 → 동일 키에서 같은 ID, 다른 키에서 승인 한 건 | `concurrentSameKeyCommitsOneAttemptAndReturnsSameBody`, `concurrentDifferentKeysCommitAtMostOneApproval` | NFR-01 |
| QA-06 | 로컬 파일 DB로 구동 → 주문 생성 → 재시작 → 해당 주문 ID 조회 | [수동 파일 DB 재시작 확인](verification.md) | NFR-02 |

[요구사항 분석서](requirements-analysis.md) · [데이터 정의서](data-definition.md) · [순서도](flowcharts.md)
