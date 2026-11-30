-- 演示数据：一笔已支付订单 + 一张未核销票券。
-- CHECKER 账号由 CheckinUserSeeder 用 BCrypt(12) 写入，避免明文哈希入库。
INSERT INTO orders(id, order_no, user_id, showtime_id, status) VALUES (1, 'ORD-DEMO-0001', 1, 9, 'PAID');

INSERT INTO ticket(id, ticket_code, order_id, order_no, showtime_id, showtime_seat_id, seat_label, price, checked_in)
VALUES (1, 'TKT-DEMO-0001', 1, 'ORD-DEMO-0001', 9, 101, 'A-01', 45.00, 0);
