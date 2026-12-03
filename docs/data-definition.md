# 데이터 정의서

기준: [schema.sql](../src/main/resources/schema.sql). 이름은 DB의 `snake_case`입니다. API는 `camelCase`를 사용합니다. 금액은 원화 정수 `BIGINT`이며, 해당 필드의 유효 범위는 1~1,000,000,000원입니다.

## 1. ERD

```mermaid
erDiagram
  PRODUCTS ||--o{ ORDER_ITEMS : "상품 참조"
  ORDERS ||--o{ ORDER_ITEMS : "주문 구성"
  ORDERS ||--o{ PAYMENTS : "결제 시도"
  PRODUCTS {
    VARCHAR32 id PK
    VARCHAR120 name
    BIGINT price
  }
  ORDERS {
    UUID id PK
    VARCHAR10 status
    BIGINT total_amount
    TIMESTAMP_TZ created_at
  }
  ORDER_ITEMS {
    UUID order_id PK, FK
    VARCHAR32 product_id PK, FK
    VARCHAR120 product_name
    INTEGER quantity
    BIGINT unit_price
  }
  PAYMENTS {
    UUID id PK
    UUID order_id FK
    VARCHAR80 idempotency_key
    BIGINT amount
    VARCHAR10 outcome
    VARCHAR10 status
    VARCHAR10 order_status
    TIMESTAMP_TZ created_at
  }
```

모든 컬럼에 NULL을 허용하지 않습니다. ERD의 품목 0..N은 스키마에서 읽을 수 있는 관계입니다. 애플리케이션은 주문당 **1~20개 품목**을 요구하고 주문과 품목을 함께 저장합니다.

## 2. 컬럼·제약조건

### products | 상품 카탈로그

| 컬럼 | 자료형 | 제약과 의미 |
|---|---|---|
| `id` | `VARCHAR(32)` | PK, 상품 코드 |
| `name` | `VARCHAR(120)` | 현재 상품명 |
| `price` | `BIGINT` | 현재 단가, 범위 CHECK |

초기 상품: P100 Studio Mug 12,000원 · P200 Desk Mat 28,000원 · P300 Cotton Tote 16,000원. 결제와 이커머스 흐름을 재현하기 위한 데모 데이터입니다.

### orders | 주문

| 컬럼 | 자료형 | 제약과 의미 |
|---|---|---|
| `id` | `UUID` | PK; 앱에서 UUID 생성 |
| `status` | `VARCHAR(10)` | CHECK: `PENDING`, `PAID` |
| `total_amount` | `BIGINT` | 품목 합계; 범위 CHECK |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | 기본값: DB `CURRENT_TIMESTAMP` |

### order_items | 주문 품목

| 컬럼 | 자료형 | 제약과 의미 |
|---|---|---|
| `order_id` | `UUID` | 복합 PK, `orders.id` FK |
| `product_id` | `VARCHAR(32)` | 복합 PK, `products.id` FK |
| `product_name` | `VARCHAR(120)` | 주문 시점 상품명 |
| `quantity` | `INTEGER` | CHECK: 1~100 |
| `unit_price` | `BIGINT` | 주문 시점 단가; 범위 CHECK |

`(order_id, product_id)`는 중복 품목을 방지합니다. API 필드 `lineTotal`은 `quantity × unit_price`로 계산하며 DB에 따로 저장하지 않습니다.

### payments | 모의 결제 시도

| 컬럼 | 자료형 | 제약과 의미 |
|---|---|---|
| `id` | `UUID` | PK; 앱에서 UUID 생성 |
| `order_id` | `UUID` | `orders.id` FK |
| `idempotency_key` | `VARCHAR(80)` | `order_id`와 복합 UNIQUE. API에서 허용 문자 확인 |
| `amount` | `BIGINT` | 검증된 금액; 범위 CHECK |
| `outcome` | `VARCHAR(10)` | 요청된 모의 분기: `APPROVE`, `DECLINE` |
| `status` | `VARCHAR(10)` | 결제 결과: `APPROVED`, `DECLINED` |
| `order_status` | `VARCHAR(10)` | 시도 시점의 주문 결과: `PAID`, `PENDING` |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | 기본값: DB `CURRENT_TIMESTAMP` |

세 상태 컬럼의 조합은 `APPROVE → APPROVED/PAID`와 `DECLINE → DECLINED/PENDING`만 허용합니다. 주문당 하나의 승인이라는 업무 규칙은 **주문 행 잠금(`SELECT … FOR UPDATE`)과 같은 트랜잭션 안에서의 상태 검사**로 보장합니다. 복합 UNIQUE 자체는 다른 키에 대한 승인을 막지 않습니다.

## 3. 수명주기

개발 실행은 파일 기반 H2를 사용합니다. 애플리케이션 재시작은 주문·결제 데이터를 삭제하는 절차가 아닙니다. 테스트 DB는 실행용 파일과 분리합니다. 이 모델에는 고객 개인정보, 카드 정보, 실제 PG 식별자가 없습니다.

[요구사항 명세서](requirements-specification.md) · [순서도](flowcharts.md)
