# Commerce Checkout Lab

Java 17 · Spring Boot · JDBC · PostgreSQL/H2 · 토스페이먼츠 결제창. 구매자가 PG 결제창에서 인증하고, 서버가 저장된 원화 금액과 응답을 검증한 뒤 승인합니다.

**이 프로젝트에서 보여주는 것:** 서버에서 주문 금액을 검증하고, 승인 응답이 끊겼을 때 중복 승인 없이 주문 상태를 확인하는 흐름입니다. 결제가 확정된 뒤 같은 탭에서 새로고침하면 결제 승인 대신 주문 조회로 결과를 복원합니다.

[1쪽 포트폴리오 PDF](portfolio-summary.pdf) · [테스트 주문 화면](docs/checkout-mobile.png) · [검증 범위](docs/verification.md)

> 로컬 화면 및 자동 테스트와 토스페이먼츠 연동 코드를 제공하는 포트폴리오입니다. 외부 PG 샌드박스의 전체 흐름과 운영 카드 청구는 이 저장소의 자동 검증 범위에 포함되지 않습니다.

## 실행

```bash
mvn verify
java -jar target/commerce-checkout-lab-1.0.0.jar
```

기본 주소는 [http://localhost:8080](http://localhost:8080)입니다. 기본 모드는 `disabled`라서 PG API를 호출하지 않습니다. 주문 예시와 상품 UI는 확인할 수 있습니다.

**PG 테스트:** 토스페이먼츠 개발자센터에서 동일 상점의 **API 개별 연동** 테스트 키를 받습니다. 위젯 키(`gck/gsk`)가 아닌 `test_ck_`, `test_sk_` 조합을 사용합니다.

```powershell
$env:CHECKOUT_MODE = 'test'
$env:TOSS_CLIENT_KEY = '<test_ck_로 시작하는 클라이언트 키>'
$env:TOSS_SECRET_KEY = '<test_sk_로 시작하는 시크릿 키>'
java -jar target/commerce-checkout-lab-1.0.0.jar
```

상품 수량 선택 → 토스페이먼츠 결제창 → 테스트 인증 → 주문 결과 확인. 반드시 서버에 설정한 주소(`CHECKOUT_BASE_URL`)로 접속하세요. 테스트 모드에서는 카드에 청구되지 않습니다. 같은 장바구니를 다시 담기 전에 기존 주문 상태를 확인하세요.

## 운영 전환

- [토스페이먼츠 전자결제 신청·심사](https://docs.tosspayments.com/guides/v2/get-started/payment-products)를 마치고 지원 결제수단과 도메인을 확인합니다.
- 운영용 **별도 PostgreSQL DB**를 만들고 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`를 지정합니다. 운영 DB에 테스트 카탈로그를 넣지 말고 실제 판매 상품·가격을 검수해 등록합니다. 기존 모의 결제 DB의 주문은 가져오지 않습니다.
- `CHECKOUT_MODE=live`, `CHECKOUT_SEED_CATALOG=false`, `CHECKOUT_BASE_URL=https://상점도메인`, 같은 MID의 `live_ck_`/`live_sk_`를 설정합니다. 서버 키는 배포 환경의 비밀 저장소에서 주입하고, 소스·GitHub·채팅·클라이언트에 넣지 않습니다.
- 기본 서버는 루프백에만 열립니다. HTTPS 리버스 프록시를 사용하고 관리자 경로는 운영자 네트워크/API 게이트웨이로 제한하세요. 로그에 콜백 쿼리, 인증 헤더 및 PG 응답 본문이 남지 않게 설정하세요. 자세한 절차는 [운영 가이드](docs/operations.md) 참조.

## API 및 문서

구매자 주문 조회·승인에는 생성 시 발급된 `X-Checkout-Token`이 필요합니다. 관리자 API는 별도 `Authorization: Bearer …` 토큰이 있어야 동작합니다.

| 방식 | 경로 | 역할 |
| --- | --- | --- |
| GET | `/api/products` | 상품 조회 |
| GET | `/api/payment-config` | 공개 결제 설정 및 클라이언트 키 |
| POST | `/api/orders` | 주문 생성 및 접근 토큰 발급 |
| GET | `/api/orders/{id}` | 구매자 주문 상태 조회 |
| POST | `/api/orders/{id}/payment/confirm` | 서버 승인 또는 기존 결과 반환 |
| POST | `/api/admin/orders/{id}/payment/cancel` | 전액 결제 취소 |
| POST | `/api/admin/orders/{id}/payment/reconcile` | PG 직접 조회로 상태 대조 |

[요구사항 분석서](docs/requirements-analysis.md) · [명세서](docs/requirements-specification.md) · [데이터 정의서 및 ERD](docs/data-definition.md) · [순서도](docs/flowcharts.md) · [포트폴리오](PORTFOLIO.md) · [PDF](portfolio-summary.pdf) · [검증 범위](docs/verification.md)
