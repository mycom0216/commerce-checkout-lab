# 데이터 정의서

원화 금액은 BIGINT 정수, 식별자는 UUID, 타임스탬프는 시간대와 함께 저장.

| 테이블 | 컬럼 및 제약 |
| --- | --- |
| products | id PK, name, price(1~1,000,000,000) |
| orders | id PK, status, total_amount, token_hash(SHA-256), payment_mode, payment_key(UNIQUE), approval_id, approval_started_at, cancellation_id, cancellation_started_at, cancellation_reason, created_at, updated_at |
| order_items | order_id FK, product_id FK (복합 PK), product_name, quantity(1~100), unit_price |

`payment_key`는 PG의 거래 식별자이며 주문당 하나로 고정된다. 승인/취소 UUID는 별도 멱등키다. 한 주문의 상태가 불확실해도 그 키를 해제하지 않는다. 결제창 SDK와 백엔드에 서로 다른 키 유형을 쓰고, 시크릿 키와 카드 데이터는 이 DB에 저장하지 않는다. 시드 상품·시뮬레이션 DB는 운영 DB와 별개다.

```mermaid
erDiagram
    PRODUCTS ||--o{ ORDER_ITEMS : "상품 참조"
    ORDERS ||--|{ ORDER_ITEMS : "주문 가격 스냅샷"
    PRODUCTS { string id PK }
    ORDERS {
        uuid id PK
        string payment_key UK
        uuid approval_id
        uuid cancellation_id
    }
    ORDER_ITEMS {
        uuid order_id PK,FK
        string product_id PK,FK
    }
```
