# Commerce Checkout Lab

Java 주문·결제 백엔드 포트폴리오입니다. 상품 조회부터 주문 생성, 모의 결제 승인·거절, 결제 재시도까지 하나의 REST API 흐름으로 구현합니다.

> 개인 포트폴리오 프로젝트입니다. 실제 결제나 외부 PG 연결은 없고, 카드 정보나 고객 개인정보를 입력받지 않습니다. 인증이 없는 로컬 데모이므로 공개 서버에 그대로 배포하지 않습니다.

## 핵심 설계

- **가격은 서버에서 계산:** 주문 요청은 상품 ID와 수량만 받습니다. 상품명과 단가를 주문에 남겨 상품 정보 변경과 결제 금액을 분리합니다. 금액은 KRW 정수입니다.
- **재시도를 안전하게 처리:** 주문과 멱등 키의 조합으로 결제 결과를 저장합니다. 같은 키와 같은 요청은 이전 결제 결과를 돌려주고, 동일 키의 다른 요청은 충돌로 처리합니다.
- **중복 승인 방지:** 결제 요청은 한 트랜잭션에서 해당 주문 행을 잠근 상태로 판단합니다. 결제가 거절되면 다른 키로 다시 시도할 수 있지만, 승인된 주문은 두 번째 승인을 허용하지 않습니다.

## 로컬 실행

JDK 17 이상과 Maven 3.9 이상이 필요합니다. Windows PowerShell 또는 macOS/Linux 터미널에서 저장소 루트로 이동해 실행하세요.

```shell
mvn -B verify
java -jar target/commerce-checkout-lab-1.0.0.jar
```

다른 터미널에서 `python scripts/smoke.py`를 실행하면 상품 조회부터 **거절 → 승인 → 재전송 → 추가 승인 차단 → 주문 재조회**까지 확인할 수 있습니다. Windows에서 `python` 대신 `py`를 사용해도 됩니다. Python 3 표준 라이브러리만 필요합니다.

- 주소: `http://127.0.0.1:8080`
- 데이터: 로컬 파일 기반 H2; 테스트는 별도 인메모리 DB 사용
- 테스트 상품 `P100`은 12,000원이며, 스모크 테스트는 상품 API에서 가격을 읽어서 결제합니다.

## API 요약

| 메서드 | 경로 | 성공 | 역할 |
| --- | --- | --- | --- |
| GET | `/api/products` | 200 | 테스트 상품 조회 |
| POST | `/api/orders` | 201 | 주문 생성 |
| GET | `/api/orders/{id}` | 200 | 주문 상세와 상태 조회 |
| POST | `/api/orders/{id}/payments` | 200 | 주문 금액 검증 및 모의 결제 |

주문 요청 예시: `{"items":[{"productId":"P100","quantity":2}]}`

모의 결제 요청 예시: `{"amount":24000,"outcome":"APPROVE"}`. 요청 헤더에 `Idempotency-Key: demo-payment-01`을 넣습니다. `outcome`은 승인/거절 경로를 재현하기 위한 로컬 테스트 전용 필드입니다.

## 문서

- [요구사항 분석서](docs/requirements-analysis.md)
- [요구사항 명세서](docs/requirements-specification.md)
- [데이터 정의서 및 ERD](docs/data-definition.md)
- [업무 순서도](docs/flowcharts.md)
- [포트폴리오](PORTFOLIO.md) · [1페이지 요약 PDF](portfolio-summary.pdf)
- [로컬 검증 결과](docs/verification.md)

공고에서 제시한 Java, REST API, RDBMS/SQL, 주문·결제 업무에 맞춰 범위를 정했습니다. 실제 PG 정산, 환불, 웹훅, 사용자 인증, 대용량 성능 개선은 이 프로젝트가 구현하거나 검증한 범위가 아닙니다.
