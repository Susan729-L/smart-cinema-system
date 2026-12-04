-- 共享 cinema 主库增量迁移。先备份、停写并复核，禁止对历史脚本做原地修改。
-- DDL自动提交；重复运行按information_schema检查。保留所有订单与票券。
USE cinema;
DELIMITER $$
DROP PROCEDURE IF EXISTS migrate_refund_ticket_history_v2$$
CREATE PROCEDURE migrate_refund_ticket_history_v2()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='orders' AND column_name='refunded_at') THEN
    ALTER TABLE orders ADD COLUMN refunded_at DATETIME(3) NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='ticket' AND column_name='status') THEN
    ALTER TABLE ticket ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'VALID';
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='orders' AND constraint_name='ck_orders_status') THEN
    ALTER TABLE orders DROP CHECK ck_orders_status;
  END IF;
  ALTER TABLE orders ADD CONSTRAINT ck_orders_status CHECK(status IN ('PENDING','PAID','CANCELLED','REFUNDED'));
  IF NOT EXISTS (SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='ticket' AND constraint_name='ck_ticket_status') THEN
    ALTER TABLE ticket ADD CONSTRAINT ck_ticket_status CHECK(status IN ('VALID','VOIDED'));
  END IF;
END$$
CALL migrate_refund_ticket_history_v2()$$
DROP PROCEDURE migrate_refund_ticket_history_v2$$
DELIMITER ;
-- 历史退款记录可能已存在但订单仍PAID、票券已物理删除：必须人工对账，禁止推断修复。
SELECT r.order_no,o.status,COUNT(*) AS refund_rows FROM refund_record r
LEFT JOIN orders o ON o.order_no=r.order_no GROUP BY r.order_no,o.status;
