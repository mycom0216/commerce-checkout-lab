# 주문과 결제 순서도

```mermaid
sequenceDiagram
    actor User as 구매자
    participant UI as 상점 브라우저
    participant API as 주문 서버
    participant DB as DB
    participant PG as 토스페이먼츠
    User->>UI: 상품 및 수량 선택
    UI->>API: 주문 생성
    API->>DB: 가격 스냅샷 주문 저장
    API-->>UI: 주문번호 / 서버 금액 / 주문 토큰
    UI->>PG: SDK로 호스티드 결제창 요청
    PG-->>UI: 성공/실패 URL로 복귀
    UI->>API: 토큰 + paymentKey + amount
    API->>DB: 주문 금액 비교 / 키·멱등키 저장
    API->>PG: 서버 승인 요청
    alt 검증된 승인
        API->>DB: PAID
    else 불확실
        API->>PG: 동일 paymentKey 조회
        API->>DB: PG 조회 결과가 확인될 때만 상태 변경
    end
    API-->>UI: 확정 상태 또는 재확인 안내
```

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> CONFIRMING: 승인 준비
    CONFIRMING --> PAID: PG DONE 확인
    CONFIRMING --> FAILED: 확정 거절/만료
    CONFIRMING --> REVIEW: 부분 취소 등 별도 확인
    PAID --> CANCELLING: 관리자 취소 요청
    PAID --> CANCELLED: 외부 전액취소를 대조
    PAID --> REVIEW: 부분 취소를 대조
    CANCELLING --> CANCELLED: PG 취소 및 잔액 0
    CANCELLING --> REVIEW: 불일치 확인
    REVIEW --> CANCELLED: PG 전액취소 확인
    REVIEW --> PAID: 정상 승인 상태를 재검증
```
