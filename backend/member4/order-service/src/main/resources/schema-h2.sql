-- 订单服务本地 H2 库结构（local profile；MySQL 版见 sql/schema-mysql.sql）
-- 注意：updated_at 无 ON UPDATE 自动维护（H2 不支持），由业务 SQL 显式维护或忽略

CREATE TABLE IF NOT EXISTS orders (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  showtime_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  showtime_seat_id BIGINT NOT NULL,
  seat_code VARCHAR(32) NOT NULL DEFAULT '',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  amount DECIMAL(10,2) NOT NULL,
  idempotency_key VARCHAR(64) NOT NULL,
  expire_at TIMESTAMP NOT NULL,
  lock_token VARCHAR(64) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  paid_at TIMESTAMP NULL,
  cancelled_at TIMESTAMP NULL,
  refunded_at TIMESTAMP NULL,
  CONSTRAINT uk_orders_order_no UNIQUE (order_no),
  CONSTRAINT uk_orders_idem UNIQUE (idempotency_key),
  CONSTRAINT ck_orders_status CHECK (status IN ('PENDING','PAID','CANCELLED','REFUNDED'))
);
CREATE INDEX IF NOT EXISTS idx_orders_user_created ON orders (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_orders_showtime_status ON orders (showtime_id, status);

CREATE TABLE IF NOT EXISTS showtime_seat (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  showtime_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  seat_code VARCHAR(32) NOT NULL,
  seat_row INT NOT NULL,
  seat_number INT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
  order_id BIGINT NULL,
  lock_token VARCHAR(64) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_showtime_seat UNIQUE (showtime_id, seat_id),
  CONSTRAINT ck_seat_status CHECK (status IN ('AVAILABLE','HELD','SOLD'))
);
CREATE INDEX IF NOT EXISTS idx_seat_showtime_status ON showtime_seat (showtime_id, status);

-- 与成员5一致：event_id PK / aggregate_id / event_type / payload / status / created_at / sent_at
-- H2 用 TEXT 存 JSON 文本（H2 JSON 列会把字符串当 JSON 字符串值）；MySQL 版为 JSON 类型
CREATE TABLE IF NOT EXISTS outbox_event (
  event_id VARCHAR(64) NOT NULL PRIMARY KEY,
  aggregate_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(64) NOT NULL,
  payload TEXT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  sent_at TIMESTAMP NULL
);
CREATE INDEX IF NOT EXISTS idx_outbox_status ON outbox_event (status, created_at);

-- 成员5建表：ticket / checkin_record；订单服务支付成功写入，不维护 checked_in
CREATE TABLE IF NOT EXISTS ticket (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_code VARCHAR(64) NOT NULL,
  order_id BIGINT NOT NULL,
  order_no VARCHAR(64) NOT NULL,
  showtime_id BIGINT NOT NULL,
  showtime_seat_id BIGINT NOT NULL,
  seat_label VARCHAR(32) NOT NULL DEFAULT '',
  price DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  status VARCHAR(16) NOT NULL DEFAULT 'VALID',
  checked_in TINYINT(1) NOT NULL DEFAULT 0,
  checked_at TIMESTAMP NULL,
  operator_id BIGINT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_ticket_ticket_code UNIQUE (ticket_code),
  CONSTRAINT uk_ticket_showtime_seat UNIQUE (showtime_id, showtime_seat_id)
);
CREATE INDEX IF NOT EXISTS idx_ticket_order_no ON ticket (order_no);

-- 成员4 自有支撑表
CREATE TABLE IF NOT EXISTS showtime_sale_gate (
  showtime_id BIGINT PRIMARY KEY,
  frozen BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS internal_operation (
  operation_id VARCHAR(128) PRIMARY KEY,
  action VARCHAR(32) NOT NULL,
  showtime_id BIGINT NOT NULL,
  version INT NOT NULL,
  status VARCHAR(32) NOT NULL,
  result_json TEXT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS reconcile_result (
  request_id VARCHAR(64) PRIMARY KEY,
  scanned INT NOT NULL,
  repaired INT NOT NULL,
  skipped INT NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 模拟退款留痕（扩展行为，随全组确认 VOIDED 状态后演进）
CREATE TABLE IF NOT EXISTS refund_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(64) NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  reason VARCHAR(128) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
