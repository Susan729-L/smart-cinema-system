-- 成员5｜检票与搜索模块 MySQL 建表语句（MySQL 8 / InnoDB / utf8mb4）
-- 前置依赖：成员2的 cinema_user 表已存在（id, username, password_hash, role_code, enabled）。
-- 本文件只创建成员5自有表；不修改 orders / showtime_seat / cinema_user。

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

CREATE TABLE IF NOT EXISTS checkin_record (
  id BIGINT NOT NULL AUTO_INCREMENT,
  ticket_id BIGINT NOT NULL,
  ticket_code VARCHAR(64) NOT NULL,
  order_no VARCHAR(64) NOT NULL,
  showtime_id BIGINT NOT NULL,
  operator_id BIGINT NOT NULL,
  operator_name VARCHAR(64) NOT NULL DEFAULT '',
  checkin_no VARCHAR(64) NOT NULL COMMENT '一次核销唯一流水号',
  checked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_checkin_ticket (ticket_id),
  UNIQUE KEY uk_checkin_no (checkin_no),
  KEY idx_checkin_ticket_code (ticket_code),
  KEY idx_checkin_checked_at (checked_at),
  KEY idx_checkin_showtime (showtime_id, checked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 若成员4已有统一 outbox_event 表且字段不同，以成员4表为准，调整实体映射而非重复建表。
CREATE TABLE IF NOT EXISTS outbox_event (
  event_id VARCHAR(64) NOT NULL,
  aggregate_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(64) NOT NULL,
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  sent_at DATETIME NULL,
  PRIMARY KEY (event_id),
  KEY idx_outbox_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 验收核对：同一票券只能有一条成功流水
-- SELECT ticket_code, COUNT(*) FROM checkin_record GROUP BY ticket_code HAVING COUNT(*) > 1;
