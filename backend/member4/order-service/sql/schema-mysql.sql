-- 订单服务 MySQL 8 建表（P1，库 cinema，与成员2/5 共享）
-- 执行：mysql -h 127.0.0.1 -u <user> -p cinema < sql/schema-mysql.sql
-- 与成员5口径：outbox_event 以本表为准；ticket 与成员5 schema.sql 完全一致（IF NOT EXISTS 幂等）

CREATE TABLE IF NOT EXISTS orders (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_no VARCHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  showtime_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  showtime_seat_id BIGINT NOT NULL,
  seat_code VARCHAR(32) NOT NULL DEFAULT '',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  amount DECIMAL(10,2) NOT NULL,
  idempotency_key VARCHAR(64) NOT NULL,
  expire_at DATETIME(3) NOT NULL,
  lock_token VARCHAR(64) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  paid_at DATETIME(3) NULL,
  cancelled_at DATETIME(3) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_order_no (order_no),
  UNIQUE KEY uk_orders_idem (idempotency_key),
  KEY idx_orders_user_created (user_id, created_at),
  KEY idx_orders_showtime_status (showtime_id, status),
  CONSTRAINT ck_orders_status CHECK (status IN ('PENDING','PAID','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS showtime_seat (
  id BIGINT NOT NULL AUTO_INCREMENT,
  showtime_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  seat_code VARCHAR(32) NOT NULL,
  seat_row INT NOT NULL,
  seat_number INT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
  order_id BIGINT NULL,
  lock_token VARCHAR(64) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_showtime_seat (showtime_id, seat_id),
  KEY idx_seat_showtime_status (showtime_id, status),
  CONSTRAINT ck_seat_status CHECK (status IN ('AVAILABLE','HELD','SOLD'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS outbox_event (
  event_id VARCHAR(64) NOT NULL,
  aggregate_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(64) NOT NULL,
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  sent_at DATETIME(3) NULL,
  PRIMARY KEY (event_id),
  KEY idx_outbox_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 成员5建表（成员4支付成功事务写入；核销由成员5完成）
CREATE TABLE IF NOT EXISTS ticket (
  id BIGINT NOT NULL AUTO_INCREMENT,
  ticket_code VARCHAR(64) NOT NULL COMMENT '票券码，唯一',
  order_id BIGINT NOT NULL,
  order_no VARCHAR(64) NOT NULL,
  showtime_id BIGINT NOT NULL,
  showtime_seat_id BIGINT NOT NULL,
  seat_label VARCHAR(32) NOT NULL DEFAULT '',
  price DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  checked_in TINYINT(1) NOT NULL DEFAULT 0,
  checked_at DATETIME NULL,
  operator_id BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ticket_ticket_code (ticket_code),
  UNIQUE KEY uk_ticket_showtime_seat (showtime_id, showtime_seat_id),
  KEY idx_ticket_order_no (order_no),
  KEY idx_ticket_checked_at (checked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS showtime_sale_gate (
  showtime_id BIGINT PRIMARY KEY,
  frozen TINYINT(1) NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS internal_operation (
  operation_id VARCHAR(128) PRIMARY KEY,
  action VARCHAR(32) NOT NULL,
  showtime_id BIGINT NOT NULL,
  version INT NOT NULL,
  status VARCHAR(32) NOT NULL,
  result_json TEXT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reconcile_result (
  request_id VARCHAR(64) PRIMARY KEY,
  scanned INT NOT NULL,
  repaired INT NOT NULL,
  skipped INT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS refund_record (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_no VARCHAR(64) NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  reason VARCHAR(128) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_refund_order_no (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
