SET NAMES utf8mb4;
USE cinema_schedule;
CREATE TABLE IF NOT EXISTS operation_result (
  operation_id VARCHAR(64) NOT NULL,
  showtime_id BIGINT NOT NULL,
  phase VARCHAR(32) NOT NULL,
  response TEXT NOT NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY(operation_id,showtime_id,phase),
  FOREIGN KEY(operation_id) REFERENCES business_operation(operation_id)
);
