# 검증 범위

- `mvn verify`: 실제 HTTP로 앱을 호출하고 로컬에 독립된 PG 테스트 서버를 띄운다. 승인 Basic 인증과 멱등키, 주문 접근 차단, 금액 검증, 기존 모의 API 제거, 동일/상이 키 동시성, 응답 유실 시 복구, 거절/불일치, 관리자 전액취소와 부분취소 대조를 검사한다.
- `python3 scripts/smoke.py`: 패키지한 JAR의 화면·콜백 경로, 상품/주문, 주문 인증 및 기본 결제 차단을 검증한다.
- 실제 PG 샌드박스의 결제 인증부터 승인/취소까지는 해당 상점의 테스트 키를 연결한 뒤 별도 점검한다. 외부 계약 상태, 운영 카드 결제 및 카드 청구는 자동 테스트 대상이 아니다. 테스트 실행에 카드 번호나 실제 가맹점 시크릿 키는 필요하지 않다.
- 모바일 크기(390×844) Chromium에서 주문 화면을 열고, 브라우저 테스트용 SDK 응답으로 주문 금액 전달과 성공 URL 복귀를 확인했다. 경로의 결제 금액을 1원으로 바꾼 경우 서버가 400으로 거부하고 브라우저가 결제 쿼리를 주소창에서 제거했다. [테스트 주문 화면](checkout-mobile.png)
- HTTP 통합 테스트를 Java 17에서 H2와 PostgreSQL 17로 각각 실행하여 통과했다. 전용 테스트 PostgreSQL DB를 준비한 뒤 `mvn verify -Dcheckout.test.datasource=jdbc:postgresql://127.0.0.1:5432/checkout_test -Dcheckout.test.username=checkout`로 다시 실행할 수 있다. 운영 DB로 실행하지 않는다.
- 관리자 대조 API 회귀 테스트는 결제 키가 없는 주문(409), PG 결과 없음·금액 불일치(502), 기존 상태 유지 및 정상 응답 복구를 확인한다.
- `node --test scripts/checkout-result.test.mjs`: 테스트용 HTTP 응답으로 확정 상태(PAID/FAILED/CANCELLED) 새로고침 시 주문 조회만 호출하는지, 상품 목록으로 돌아가면 복원이 끝나는지, 확정 상태 조회 때 PG 키를 버리는지 확인한다. 외부 PG는 호출하지 않는다.
